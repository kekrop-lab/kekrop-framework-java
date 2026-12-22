package org.kekrop.web.core.problem;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.util.List;
import java.util.Objects;
import org.eclipse.jetty.http.HttpStatus;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.KekropViolation;

/**
 * The RFC 7807 "Problem Details" body every error response this framework produces uses
 * ({@code WEB-CORE-PROBLEM-1}): {@code {"status":…, "title":…, "detail":…, "code":…, "errors":[…]}} — one shape for a {@code 400} parse failure, a {@code 404}, a
 * {@code 405}, a {@code 415} and a {@code 500} alike, never a per-case shape.
 *
 * <p><b>Five members, spelled exactly this way</b> — {@link #status()}, {@link #title()},
 * {@link #detail()}, {@link #code()}, {@link #errors()} — the first three matching RFC 7807 §3.1's own
 * field names, since a consumer (or the end-to-end rig) reads this body by those exact names;
 * {@code code} and {@code errors} are this framework's own RFC 9457 §3.2 extension members
 * (WEB-CORE-PROBLEM-5, see the note below). {@code type} and {@code instance} are both optional
 * under the RFC
 * and are deliberately omitted here: this framework names no per-problem-type URI and no per-occurrence
 * instance URI, so there is nothing honest to put in either field.
 *
 * <p><b>{@link #code()} is always present, {@link #errors()} is omitted from the serialized body when
 * empty</b>: a {@code code} is meaningful on every error response, while an
 * empty {@code errors} list carries no information a client needs to see — {@link
 * JsonInclude.Include#NON_EMPTY} on this one component is what {@link
 * org.kekrop.web.core.json.KekropJson}'s own module-wide {@link JsonInclude.Include#NON_NULL} setting
 * alone would not buy (that setting omits a {@code null}, never a non-null empty collection).
 *
 * <p><b>Each {@link #errors()} entry is a {@link KekropViolation}</b>: {@code code}, plus {@code field},
 * {@code in} (the request source of a bound value) and {@code allowed} (an unknown enum's accepted
 * constants) whenever the violation carries them — an absent one is omitted, never written as
 * {@code null}. The bound-value {@code 422} is built by {@link ParameterProblem}.
 *
 * <p><b>Serialized through {@link org.kekrop.web.core.json.KekropJson}</b>, never Jackson directly
 * ({@code WEB-CORE-JSON-4}) — as a Java record, its components serialize under their own
 * declared names with no extra annotation needed, {@code errors}'s inclusion rule above excepted.
 *
 * <p><b>{@link #internalServerError()} takes no argument, on purpose.</b> Every other named factory
 * accepts a caller-supplied {@code detail}, but a {@code 500} must never leak an exception's own message
 * or a stack trace to the client (an unhandled exception is a {@code 500}, logged in full, with nothing
 * leaking into the response). Making the detail un-parameterizable for this one factory enforces that
 * rule structurally, rather than trusting every caller to remember it. The same reasoning is why it
 * never accepts violations either — a {@code 500} carries no application-supplied data of any kind.
 *
 * <p><b>The named factories below carry FIXED, framework-defined codes</b> — never derived from
 * {@code status} at call time, so every framework-produced error answers with its exact fixed code. A consumer-thrown exception's own code (resolved from
 * {@code @ErrorCode}, with a status-derived fallback when none is declared) is {@code
 * kekrop-web-handler}'s own build-time concern and reaches this class only through the
 * general {@link #of(int, String, String, String)}/{@link #of(int, String, String, String, List)}
 * factories, which take {@code code} (and, for the latter, {@code errors}) as an explicit argument —
 * this module never derives one on a caller's behalf for those.
 *
 * <p><b>{@link #errors()} tolerates an absent or explicit-{@code null} {@code errors} field on
 * deserialization</b>, normalizing it to an empty list ({@link Nulls#AS_EMPTY} via {@link JsonSetter} on
 * that one component) — the read-side mirror of the write-side omission above: a response this framework itself
 * produced with no violations round-trips back through {@link org.kekrop.web.core.json.KekropJson}
 * without failing, and {@link #errors()} is never {@code null} in memory either way. This applies only
 * to Jackson-driven deserialization; a direct {@code new ProblemDetails(...)} call (or the {@code of}
 * factories below) still fails fast on an explicit {@code null} argument via the compact constructor's
 * own {@link Objects#requireNonNull}.
 *
 * @param status the HTTP status code, in the valid range {@code 100..599}
 * @param title  a short, human-readable summary of the problem type (e.g. {@code "Bad Request"}), never
 *               {@code null} or blank
 * @param detail a human-readable explanation specific to this occurrence, never {@code null} or blank
 * @param code   the machine-readable problem code, {@code UPPER_SNAKE}, never {@code null} or blank —
 *               always present, on every error response
 * @param errors the individual violations this occurrence reports, e.g. one entry per rejected field of
 *               a failed validation — never {@code null} in memory, possibly empty, omitted from the
 *               serialized body when empty; an absent or {@code null} value on
 *               deserialization is normalized to an empty list
 */
public record ProblemDetails(
        int status,
        @NotNull String title,
        @NotNull String detail,
        @NotNull String code,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) @JsonSetter(nulls = Nulls.AS_EMPTY) @NotNull
                List<KekropViolation> errors) {

    /**
     * The fixed, generic {@link #detail()} {@link #internalServerError()} always uses — deliberately
     * never derived from the actual failure, so nothing internal ever reaches the client.
     */
    public static final @NotNull String GENERIC_INTERNAL_SERVER_ERROR_DETAIL =
            "An unexpected error occurred.";

    /** The title used for a status that has no standard reason phrase. */
    private static final @NotNull String UNKNOWN_STATUS_TITLE = "Error";

    /** The title of a {@code 500}, the one standard phrase the status table words differently. */
    private static final @NotNull String INTERNAL_SERVER_ERROR_TITLE = "Internal Server Error";

    /**
     * Canonical constructor: validates every component and takes an immutable copy of {@code errors}.
     *
     * @throws NullPointerException     if {@code title}, {@code detail}, {@code code} or {@code errors} is
     *                                  {@code null}
     * @throws IllegalArgumentException if {@code status} is outside {@code 100..599}, or {@code title},
     *                                  {@code detail} or {@code code} is blank
     */
    public ProblemDetails {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(errors, "errors");
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException(
                    "ProblemDetails.status must be a valid HTTP status code (100-599), "
                            + "got "
                            + status
                            + ".");
        }
        if (title.isBlank()) {
            throw new IllegalArgumentException("ProblemDetails.title must not be blank.");
        }
        if (detail.isBlank()) {
            throw new IllegalArgumentException("ProblemDetails.detail must not be blank.");
        }
        if (code.isBlank()) {
            throw new IllegalArgumentException("ProblemDetails.code must not be blank.");
        }
        errors = List.copyOf(errors);
    }

    /**
     * Creates a {@link ProblemDetails} with an explicit status, title, detail and code, and no
     * violations.
     *
     * @param status the HTTP status code, in the valid range {@code 100..599}
     * @param title  a short, human-readable summary of the problem type, never {@code null} or blank
     * @param detail a human-readable explanation specific to this occurrence, never {@code null} or
     *               blank
     * @param code   the machine-readable problem code, {@code UPPER_SNAKE}, never {@code null} or blank
     * @return the new instance, never {@code null}
     */
    public static @NotNull ProblemDetails of(
            int status, @NotNull String title, @NotNull String detail, @NotNull String code) {
        return new ProblemDetails(status, title, detail, code, List.of());
    }

    /**
     * Creates a {@link ProblemDetails} with an explicit status, title, detail, code and violation list.
     *
     * @param status the HTTP status code, in the valid range {@code 100..599}
     * @param title  a short, human-readable summary of the problem type, never {@code null} or blank
     * @param detail a human-readable explanation specific to this occurrence, never {@code null} or
     *               blank
     * @param code   the machine-readable problem code, {@code UPPER_SNAKE}, never {@code null} or blank
     * @param errors the violations this occurrence reports, never {@code null}, possibly empty; copied,
     *               never retained by reference
     * @return the new instance, never {@code null}
     */
    public static @NotNull ProblemDetails of(
            int status,
            @NotNull String title,
            @NotNull String detail,
            @NotNull String code,
            @NotNull List<KekropViolation> errors) {
        return new ProblemDetails(status, title, detail, code, errors);
    }

    /**
     * A {@code 400 Bad Request} problem, fixed code {@code MALFORMED_REQUEST} — the general {@code 400}
     * shape; a value-parse or JSON-body-parse failure carries its own explicit
     * {@code @ErrorCode} instead (see
     * {@link org.kekrop.web.core.parse.KekropValueParseException},
     * {@link org.kekrop.web.core.json.KekropJsonParseException}), resolved by {@code
     * kekrop-web-handler}, never by this factory.
     *
     * @param detail a human-readable explanation specific to this occurrence, never {@code null} or
     *               blank
     * @return the new instance, never {@code null}
     */
    public static @NotNull ProblemDetails badRequest(@NotNull String detail) {
        return of(400, "Bad Request", detail, "MALFORMED_REQUEST");
    }

    /**
     * A {@code 404 Not Found} problem, fixed code {@code NOT_FOUND}.
     *
     * @param detail a human-readable explanation specific to this occurrence, never {@code null} or
     *               blank
     * @return the new instance, never {@code null}
     */
    public static @NotNull ProblemDetails notFound(@NotNull String detail) {
        return of(404, "Not Found", detail, "NOT_FOUND");
    }

    /**
     * A {@code 405 Method Not Allowed} problem, fixed code {@code METHOD_NOT_ALLOWED}.
     *
     * @param detail a human-readable explanation specific to this occurrence, never {@code null} or
     *               blank
     * @return the new instance, never {@code null}
     */
    public static @NotNull ProblemDetails methodNotAllowed(@NotNull String detail) {
        return of(405, "Method Not Allowed", detail, "METHOD_NOT_ALLOWED");
    }

    /**
     * A {@code 415 Unsupported Media Type} problem, fixed code {@code UNSUPPORTED_MEDIA_TYPE}.
     *
     * @param detail a human-readable explanation specific to this occurrence, never {@code null} or
     *               blank
     * @return the new instance, never {@code null}
     */
    public static @NotNull ProblemDetails unsupportedMediaType(@NotNull String detail) {
        return of(415, "Unsupported Media Type", detail, "UNSUPPORTED_MEDIA_TYPE");
    }

    /**
     * A {@code 500 Internal Server Error} problem, fixed code {@code INTERNAL_ERROR}, with a fixed,
     * generic {@link #detail()}
     * ({@value #GENERIC_INTERNAL_SERVER_ERROR_DETAIL}) — see this class's own Javadoc for why no
     * caller-supplied detail or violations are accepted here.
     *
     * @return the new instance, never {@code null}
     */
    public static @NotNull ProblemDetails internalServerError() {
        return of(
                500,
                INTERNAL_SERVER_ERROR_TITLE,
                GENERIC_INTERNAL_SERVER_ERROR_DETAIL,
                "INTERNAL_ERROR");
    }

    /**
     * The {@link #title()} for a status the caller does not hard-code (WEB-CORE-PROBLEM-18): the standard
     * reason phrase for a status the runtime's HTTP status table knows (404 {@code Not Found}, 422
     * {@code Unprocessable Entity}, 429 {@code Too Many Requests}), {@code "Error"} for any other status.
     * Generated dispatchers call this at runtime, so generated bytecode reaches the status table through
     * this class and never calls the third-party library itself.
     *
     * <p>Known-ness is checked explicitly: the status table answers a non-null placeholder phrase for an
     * unknown code, which must never become a title.
     *
     * <p>{@code 500} is the one exception to the table: the table words it {@code "Server Error"}, but
     * the title this framework has always sent is the full RFC 9110 phrase {@code "Internal Server
     * Error"} (the same text {@link #internalServerError()} uses), so the answer is kept byte-identical.
     * {@code kekrop-web-handler}'s OpenAPI generator restates this mapping by hand (its main sources
     * never depend on this module, WEB-HANDLER-CLASSPATH-2), so that a generated error-response
     * description equals the title the runtime sends (WEB-CORE-PROBLEM-18, WEB-HANDLER-OPENAPI-10).
     *
     * <p>Keeps no state: the answer depends on {@code status} alone.
     *
     * @param status the HTTP status code, as sent in the response line
     * @return the standard reason phrase, {@code "Internal Server Error"} for {@code 500}, or
     *         {@code "Error"} when {@code status} is not a standard status; never {@code null}
     */
    public static @NotNull String titleFor(int status) {
        if (status == 500) {
            // The status table words 500 "Server Error"; this framework has always sent the full
            // RFC 9110
            // phrase ("Internal Server Error", see internalServerError()), which must stay
            // byte-identical.
            return INTERNAL_SERVER_ERROR_TITLE;
        }
        HttpStatus.Code known = HttpStatus.getCode(status);
        return known == null ? UNKNOWN_STATUS_TITLE : known.getMessage();
    }
}
