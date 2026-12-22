package org.kekrop.web.core.server;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.DownloadFile;
import org.kekrop.web.KekropRefusal;
import org.kekrop.web.ResponseCookie;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.problem.ProblemDetails;
import org.kekrop.web.core.problem.RefusalProblem;

/**
 * The outbound half of {@link KekropWebHandler}'s contract: how a generated dispatcher writes a
 * response, without ever seeing a Jetty type.
 *
 * <p><b>Deliberately holds no Jetty type at all, not even privately</b> — the same reasoning as {@link
 * KekropWebRequest}'s own Javadoc: {@link RequestDispatchHandler} supplies this class's package-private
 * constructor with plain functional callbacks that already close over the live Jetty response and
 * callback, so this class (and its test suite) never needs a running server or a hand-written fake of a
 * multi-method Jetty interface.
 *
 * <p><b>Exactly one write per response.</b> {@link #writeJson(Object)}, {@link
 * #writeProblem(ProblemDetails)}, {@link #writeRefusal(KekropRefusal, int, String)}, {@link #writeEmpty()},
 * {@link #writeDownload(DownloadFile)}, {@link #writeRawJson(byte[])} and {@link #writeStored(int, Map,
 * String)} are the only seven ways to finish a response, and calling any second one after the first throws
 * {@link IllegalStateException} — Jetty's own completion callback may only be signalled once, and a second
 * attempt reaching it corrupts the connection state silently rather than announcing itself, which is
 * exactly the failure mode a loud, immediate exception here prevents.
 *
 * <p><b>{@link #writeDownload(DownloadFile)} is the one write method that never buffers its whole body
 * in memory.</b> The other six serialize a value to a {@code byte[]} first ({@link
 * KekropJson}, a hardcoded empty array, caller-supplied raw bytes, or a recorded body's UTF-8 bytes) — a {@link DownloadFile}'s own
 * content is a stream precisely so a large file is never materialized in the heap, so this method is
 * built on a second functional seam, {@link StreamSink}, rather than reusing {@link BodySink}'s {@code byte[]}
 * shape.
 *
 * <p><b>The automatic {@code HEAD}-from-{@code GET} body suppression lives here, transparently.</b> When
 * this instance was constructed for {@link org.kekrop.web.core.route.RouteMatch.Handled#bodyDropped()}
 * {@code == true}, every write method still computes and reports whatever {@code GET} would have sent
 * (status, headers, {@code Content-Length}) but sends zero actual body bytes — see {@link
 * RequestDispatchHandler} for where the {@code Content-Length} header is set. A consumer's own explicit
 * {@code @Head} handler is a separate {@link KekropWebHandler} entirely, invoked without this
 * suppression, and is fully responsible for its own response.
 */
public final class KekropWebResponse {

    private static final @NotNull String CONTENT_TYPE_JSON = "application/json; charset=UTF-8";
    private static final @NotNull String CONTENT_TYPE_PROBLEM =
            "application/problem+json; charset=UTF-8";

    private final @NotNull IntConsumer statusWriter;
    private final @NotNull BiConsumer<@NotNull String, @NotNull String> headerWriter;
    private final @NotNull Consumer<@NotNull ResponseCookie> cookieWriter;
    private final @NotNull BodySink bodySink;
    private final @NotNull StreamSink streamSink;
    private boolean written;
    private boolean downloadRefused;

    KekropWebResponse(
            @NotNull IntConsumer statusWriter,
            @NotNull BiConsumer<@NotNull String, @NotNull String> headerWriter,
            @NotNull Consumer<@NotNull ResponseCookie> cookieWriter,
            @NotNull BodySink bodySink,
            @NotNull StreamSink streamSink) {
        this.statusWriter = Objects.requireNonNull(statusWriter, "statusWriter must not be null");
        this.headerWriter = Objects.requireNonNull(headerWriter, "headerWriter must not be null");
        this.cookieWriter = Objects.requireNonNull(cookieWriter, "cookieWriter must not be null");
        this.bodySink = Objects.requireNonNull(bodySink, "bodySink must not be null");
        this.streamSink = Objects.requireNonNull(streamSink, "streamSink must not be null");
    }

    /**
     * Sets this response's HTTP status code. May be called any number of times before a write method
     * runs; the last call before the write wins, matching an ordinary mutable-response-object idiom.
     *
     * @param code the HTTP status code
     */
    public void status(int code) {
        statusWriter.accept(code);
    }

    /**
     * Adds a response header value. Adding a second value under an already-used name appends to that
     * header's own value list (HTTP headers may legitimately repeat) rather than replacing the first —
     * the same rule {@code org.kekrop.web.Response#header(String, String)} already documents for the
     * consumer-facing DTO this writes out.
     *
     * @param name  the header name, never {@code null}
     * @param value the header value, never {@code null}
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     */
    public void header(@NotNull String name, @NotNull String value) {
        headerWriter.accept(
                Objects.requireNonNull(name, "name must not be null"),
                Objects.requireNonNull(value, "value must not be null"));
    }

    /**
     * Attaches an outbound cookie, translated to the wire per the runtime's own {@code
     * secureCookiesRelaxed} configuration flag (see {@link RequestDispatchHandler}).
     *
     * @param cookie the outbound cookie, never {@code null}
     * @throws NullPointerException if {@code cookie} is {@code null}
     */
    public void cookie(@NotNull ResponseCookie cookie) {
        cookieWriter.accept(Objects.requireNonNull(cookie, "cookie must not be null"));
    }

    /**
     * Writes {@code body} as the JSON response body, via {@link KekropJson} (never Jackson directly, WEB-CORE-JSON-4),
     * setting {@code Content-Type: application/json}.
     *
     * @param body the value to serialize, never {@code null} (use {@link #writeEmpty()} for a
     *             {@code 204}/no-body response instead of trying to serialize a literal JSON
     *             {@code null})
     * @throws NullPointerException  if {@code body} is {@code null}
     * @throws org.kekrop.web.core.json.KekropJsonWriteException if {@code body} cannot be serialized; nothing
     *         has been recorded on the response then, so a fallback write on this instance is still safe
     * @throws IllegalStateException if this response was already written
     */
    public void writeJson(@NotNull Object body) {
        Objects.requireNonNull(body, "body must not be null");
        // Serialize BEFORE committing any header - if this throws (KekropJsonWriteException), no
        // Content-Type has been recorded yet, so a fallback writeProblem(...) on this same instance
        // (RequestDispatchHandler's own recovery path) sets Content-Type exactly once rather than
        // adding a second value on top of one this failed call already committed.
        byte[] bytes = KekropJson.writeValueAsBytes(body);
        header("Content-Type", CONTENT_TYPE_JSON);
        write(bytes);
    }

    /**
     * Writes {@code problem} as an RFC 7807 error body, setting both the response status (from {@link
     * ProblemDetails#status()}) and {@code Content-Type: application/problem+json} (WEB-CORE-PROBLEM-5).
     *
     * @param problem the problem to write, never {@code null}
     * @throws NullPointerException  if {@code problem} is {@code null}
     * @throws org.kekrop.web.core.json.KekropJsonWriteException if {@code problem} cannot be serialized;
     *         neither status nor header has been recorded then
     * @throws IllegalStateException if this response was already written
     */
    public void writeProblem(@NotNull ProblemDetails problem) {
        Objects.requireNonNull(problem, "problem must not be null");
        // Same ordering discipline as writeJson(Object): serialize first, commit status/header only
        // once the body is actually in hand.
        byte[] bytes = KekropJson.writeValueAsBytes(problem);
        status(problem.status());
        header("Content-Type", CONTENT_TYPE_PROBLEM);
        write(bytes);
    }

    /**
     * Writes a returned refusal as its problem body (WEB-CORE-REFUSAL-5), setting both the response status
     * and {@code Content-Type: application/problem+json}. The body is built through {@link
     * RefusalProblem#body(KekropRefusal, int, String)} before anything is recorded, so a refusal that cannot be
     * written leaves the response untouched and the dispatcher's fallback {@code 500} write stays possible.
     *
     * @param refusal the refusal, never {@code null}
     * @param status  its status, resolved at build time, {@code 400..499}
     * @param code    its problem code, resolved at build time, never blank
     * @throws NullPointerException     if {@code refusal} or {@code code} is {@code null}
     * @throws IllegalArgumentException if {@code status} is outside {@code 400..499} or {@code code} is blank
     * @throws IllegalStateException    if {@code refusal.detail()} is {@code null} or blank, or this response
     *                                  was already written
     * @throws org.kekrop.web.core.json.KekropJsonWriteException if the refusal cannot be serialized; nothing
     *         has been recorded on the response then
     */
    public void writeRefusal(@NotNull KekropRefusal refusal, int status, @NotNull String code) {
        byte[] bytes = RefusalProblem.body(refusal, status, code);
        status(status);
        header("Content-Type", CONTENT_TYPE_PROBLEM);
        write(bytes);
    }

    /**
     * Finishes this response with no body at all — the {@code 204} success path, or any other status a
     * caller already set via {@link #status(int)} that carries no body of its own.
     *
     * @throws IllegalStateException if this response was already written
     */
    public void writeEmpty() {
        write(new byte[0]);
    }

    /**
     * Writes {@code jsonBytes} as the response body verbatim, setting {@code Content-Type:
     * application/json} — the one write method that does NOT go through {@link KekropJson}:
     * for a caller that already holds finished, well-formed JSON bytes and must not serialize them a
     * second time. The generated API-document endpoint ({@link KekropWeb}'s handlers serving the bytes of
     * {@link org.kekrop.web.core.document.ApiDocumentAssembler}) is the one caller: the bytes it
     * hands over are already the exact document to send, and re-parsing/re-serializing them through
     * {@link KekropJson}'s own DTO-facing mapper would be pure waste — and would risk that mapper's own
     * {@code java.time}/{@code NON_NULL} configuration (WEB-CORE-JSON-1) silently reshaping a document it was never
     * asked to understand.
     *
     * @param jsonBytes the already-serialized JSON body, never {@code null}
     * @throws NullPointerException  if {@code jsonBytes} is {@code null}
     * @throws IllegalStateException if this response was already written
     */
    public void writeRawJson(byte @NotNull [] jsonBytes) {
        Objects.requireNonNull(jsonBytes, "jsonBytes must not be null");
        header("Content-Type", CONTENT_TYPE_JSON);
        write(jsonBytes);
    }

    /**
     * Sends a recorded response exactly as given (WEB-CORE-CAPTURE-5), the counterpart of what {@link
     * ResponseCapture} records. It sets no header of its own, in particular no {@code Content-Type}; the
     * transport-level {@code Content-Length} is computed as for any write.
     *
     * @param status  the HTTP status code
     * @param headers the headers to send, in iteration order, each name with its values in order; never
     *                {@code null}
     * @param body    the body text, sent as UTF-8; {@code null} for no body
     * @throws NullPointerException  if {@code headers}, a header name, a value list or a value is
     *                               {@code null}; the status and the headers before the offending entry are
     *                               then already recorded, and a fallback write on this instance is not safe
     * @throws IllegalStateException if this response was already written; nothing is changed then
     */
    public void writeStored(
            int status, @NotNull Map<String, List<String>> headers, @Nullable String body) {
        Objects.requireNonNull(headers, "headers must not be null");
        // Fail on a second write before touching status or headers, so a refused call changes
        // nothing.
        if (written) {
            markWrittenOnce();
        }
        byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        status(status);
        headers.forEach((name, values) -> values.forEach(value -> header(name, value)));
        write(bytes);
    }

    /**
     * Makes {@link #writeDownload(DownloadFile)} throw {@link UnsupportedOperationException}: a capturing
     * response cannot keep a stream.
     */
    void refuseDownloads() {
        downloadRefused = true;
    }

    /**
     * Finishes this response by streaming {@code file}'s own content — {@code Content-Type} from {@link
     * DownloadFile#contentType()}, {@code Content-Disposition: attachment} naming {@link
     * DownloadFile#fileName()}, and {@code Content-Length} from {@link DownloadFile#size()} when it is
     * known ({@code >= 0}; a negative size means genuinely unknown, and no {@code Content-Length} is sent
     * — {@link DownloadFile#size()}'s own contract). Never materializes {@code file}'s content in this
     * class — see this class's own Javadoc.
     *
     * @param file the file to stream back, never {@code null}
     * @throws NullPointerException          if {@code file} is {@code null}
     * @throws IllegalStateException         if this response was already written
     * @throws UnsupportedOperationException on the response of a {@link ResponseCapture}, before anything is
     *                                       recorded (WEB-CORE-CAPTURE-4)
     */
    public void writeDownload(@NotNull DownloadFile file) {
        Objects.requireNonNull(file, "file must not be null");
        // Refused before any header is set, so a refused download records nothing
        // (WEB-CORE-CAPTURE-4).
        if (downloadRefused) {
            throw new UnsupportedOperationException(
                    "KekropWebResponse: a streamed download cannot be captured "
                            + "(WEB-CORE-CAPTURE-4): a stream of unknown length is neither kept in a record nor read twice.");
        }
        header("Content-Type", file.contentType());
        header(
                "Content-Disposition",
                "attachment; filename=\"" + escapeQuotedString(file.fileName()) + "\"");
        if (file.size() >= 0) {
            header("Content-Length", Long.toString(file.size()));
        }
        markWrittenOnce();
        streamSink.write(file.content());
    }

    /**
     * Whether this response has already been written — checked by {@link RequestDispatchHandler} before
     * attempting its own fallback {@code 500} write on an escaped exception, since a response already
     * sent can never be un-sent.
     *
     * @return {@code true} once any write method has run
     */
    boolean isWritten() {
        return written;
    }

    private void write(byte @NotNull [] body) {
        markWrittenOnce();
        bodySink.write(body);
    }

    private void markWrittenOnce() {
        if (written) {
            throw new IllegalStateException(
                    "KekropWebResponse: a response may only be written once, but a write was already performed.");
        }
        written = true;
    }

    /**
     * Escapes {@code value} for use inside an RFC 6266 {@code quoted-string} — a literal backslash or
     * double quote in a file name would otherwise terminate the {@code Content-Disposition} parameter's
     * own value early.
     *
     * @param value the raw value to escape, never {@code null}
     * @return the escaped value, never {@code null}
     */
    private static @NotNull String escapeQuotedString(@NotNull String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /**
     * The one Jetty-facing seam {@link #writeJson(Object)}/{@link #writeProblem(ProblemDetails)}/{@link
     * #writeEmpty()} need: writing the final, already-serialized body bytes and signalling completion.
     * {@link RequestDispatchHandler} supplies the implementation, closing over the live Jetty
     * response/callback and the {@code bodyDropped} suppression flag.
     */
    @FunctionalInterface
    interface BodySink {
        void write(byte @NotNull [] body);
    }

    /**
     * The second Jetty-facing seam, {@link #writeDownload(DownloadFile)}'s own: streaming {@code
     * content} to the wire without ever buffering it whole. {@link RequestDispatchHandler} supplies the
     * implementation, closing over the live Jetty response/callback and the {@code bodyDropped}
     * suppression flag — the identical closure shape {@link BodySink} already uses, applied to a stream
     * instead of an already-materialized {@code byte[]}.
     */
    @FunctionalInterface
    interface StreamSink {
        void write(@NotNull InputStream content);
    }
}
