package org.kekrop.web.core.multipart;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.UploadedFile;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * Parses a {@code multipart/form-data} request body into a {@link MultipartFormData}
 * ({@code WEB-CORE-MULTIPART-3}) — the runtime primitive a generated dispatcher ({@code
 * kekrop-web-handler}'s {@code DispatcherGenerator}) calls once it has already decided, at
 * build time, that a {@code @Body}-annotated parameter's type carries an {@link UploadedFile} field
 * (multipart arrives through the same {@code @Body}). It is the same runtime layer everyone calls,
 * never a third-party parser directly, that {@link org.kekrop.web.core.json.KekropJson} is in front of
 * Jackson.
 *
 * <p><b>Both hard limits are enforced while streaming, never after buffering a whole part or the whole
 * request</b> — a limit is a load-bearing default, not a tuning knob.
 * This class reads {@code body} incrementally, in fixed-size chunks, and decodes the multipart framing
 * (boundary, one part's own headers, one part's own content) as bytes arrive, rather than buffering the
 * entire request first and inspecting it afterward:
 * <ul>
 *   <li>the running TOTAL is checked against {@link KekropWebConfig#maxUploadSizePerRequestBytes()}
 *   after every chunk read, aborting the instant it is crossed;</li>
 *   <li>once a part's own header block has been decoded and it is known to be a file (a
 *   {@code Content-Disposition} {@code filename} parameter is present), the bytes accumulated for THAT
 *   part alone are checked against {@link KekropWebConfig#maxUploadSizePerFileBytes()} after every
 *   chunk, before its own terminating boundary is even known to exist — a file whose declared boundary
 *   never arrives, or arrives only much later, is rejected as soon as its own content crosses the
 *   per-file limit, not once the (larger) per-request limit is finally reached.</li>
 * </ul>
 * A client cannot force this parser to hold more than roughly {@code maxUploadSizePerFileBytes} (for a
 * single file part) or {@code maxUploadSizePerRequestBytes} (for the request as a whole) in memory at
 * once, whatever it sends — never the larger of the two limits for a single oversized file.
 *
 * <p><b>Three distinct failures, three distinct statuses — never conflated.</b> {@link KekropUnsupportedMediaTypeException}
 * ({@code 415}) when the {@code Content-Type} does not honestly declare {@code multipart/form-data} with
 * a usable boundary; {@link KekropPayloadTooLargeException} ({@code 413}) when a hard limit is crossed;
 * {@link KekropMultipartParseException} ({@code 400}) when the body itself does not honour the framing
 * it declared (no boundary occurrence, a part missing its header/body separator, a part with no
 * {@code Content-Disposition} {@code name}, an incomplete body, or a read failure on the body stream).
 * A read that times out because the client is below the minimum request data rate is none of these: it
 * is not a {@code 400} but the {@code 408} of {@code WEB-CORE-BODY-6}, surfaced as an
 * {@link UncheckedIOException}.
 *
 * <p><b>Deliberately not a full RFC 2046/7578 implementation.</b> A boundary or a
 * {@code Content-Disposition} parameter value containing an escaped {@code ";"} inside a quoted string,
 * or an RFC 2231 encoded-word filename, is not honoured — no real HTTP client this framework has been
 * asked to serve produces either shape; both are out of scope for this parser.
 */
public final class MultipartParser {

    private static final @NotNull String MULTIPART_MEDIA_TYPE = "multipart/form-data";
    private static final @NotNull String DEFAULT_FILE_CONTENT_TYPE = "application/octet-stream";
    private static final byte @NotNull [] HEADER_BODY_SEPARATOR =
            "\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final int READ_CHUNK_SIZE = 8192;

    private MultipartParser() {}

    /**
     * Parses {@code body} as {@code multipart/form-data}, per {@code contentType}'s own boundary
     * parameter, enforcing {@code config}'s two hard upload limits while it reads.
     *
     * @param contentType the request's own {@code Content-Type} header value, or {@code null} if none
     *                    was sent
     * @param body        the request body stream, never {@code null} — read incrementally, to its end
     *                    or to whichever hard limit is crossed first, by this call
     * @param config      the runtime configuration carrying the two hard upload limits, never
     *                    {@code null}
     * @return the parsed fields and files, never {@code null}
     * @throws KekropUnsupportedMediaTypeException if {@code contentType} does not declare {@code
     *                                              multipart/form-data} with a usable boundary
     * @throws KekropPayloadTooLargeException      if the whole request or a single file part exceeds its
     *                                              configured hard limit
     * @throws KekropMultipartParseException       if the body does not honour the multipart framing it
     *                                              declared, or cannot be read at all (a read timeout excepted, see below)
     * @throws UncheckedIOException                if reading the body timed out (a client below the minimum request
     *                                             data rate, WEB-CORE-BODY-6); the dispatcher answers it with a 408
     * @throws NullPointerException if {@code body} or {@code config} is {@code null}
     */
    public static @NotNull MultipartFormData parse(
            @Nullable String contentType,
            @NotNull InputStream body,
            @NotNull KekropWebConfig config) {
        Objects.requireNonNull(body, "body must not be null");
        Objects.requireNonNull(config, "config must not be null");
        String boundary = extractBoundary(contentType);
        byte[] openDelimiter = ("--" + boundary).getBytes(StandardCharsets.US_ASCII);
        return new StreamingRun(
                        openDelimiter,
                        config.maxUploadSizePerFileBytes(),
                        config.maxUploadSizePerRequestBytes())
                .run(body);
    }

    private static @NotNull String extractBoundary(@Nullable String contentType) {
        if (contentType == null) {
            throw new KekropUnsupportedMediaTypeException(
                    "Expected a 'multipart/form-data' request, but no Content-Type header was sent.");
        }
        String[] segments = contentType.split(";");
        String mediaType = segments[0].trim();
        if (!mediaType.equalsIgnoreCase(MULTIPART_MEDIA_TYPE)) {
            throw new KekropUnsupportedMediaTypeException(
                    "Expected a 'multipart/form-data' request, got Content-Type '"
                            + mediaType
                            + "'.");
        }
        for (int i = 1; i < segments.length; i++) {
            String segment = segments[i].trim();
            int eq = segment.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String key = segment.substring(0, eq).trim();
            if (key.equalsIgnoreCase("boundary")) {
                String value = unquote(segment.substring(eq + 1).trim());
                if (value.isEmpty()) {
                    break;
                }
                return value;
            }
        }
        throw new KekropUnsupportedMediaTypeException(
                "Content-Type declares 'multipart/form-data' but names no usable 'boundary' parameter.");
    }

    private static @NotNull String unquote(@NotNull String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1)
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\");
        }
        return value;
    }

    /**
     * Which framing element {@link StreamingRun} is currently accumulating bytes for.
     */
    private enum Stage {
        /** Between parts (or before the first one): looking for the next boundary occurrence. */
        SEEKING_PART,
        /** Accumulating one part's own header block, up to its {@code "\r\n\r\n"} separator. */
        HEADERS,
        /** Accumulating one part's own content, up to the next boundary occurrence. */
        BODY,
        /** The terminal boundary ({@code "--boundary--"}) has been seen; nothing more to read. */
        DONE
    }

    /**
     * One incremental parse of a single request body — instantiated fresh per {@link #parse} call, never
     * reused, so its mutable fields never leak across requests. Reads {@code body} in {@value
     * #READ_CHUNK_SIZE}-byte chunks into a single growable {@link ByteAccumulator}, decoding as much of
     * the multipart framing as each chunk newly makes possible before requesting more input — this is
     * what lets the per-file limit fire mid-file, without waiting for that file's own terminating
     * boundary to ever arrive.
     */
    private static final class StreamingRun {

        private final byte @NotNull [] openDelimiter;
        private final long maxFileBytes;
        private final long maxRequestBytes;

        private final @NotNull ByteAccumulator acc = new ByteAccumulator();
        private final @NotNull Map<String, List<String>> fields = new LinkedHashMap<>();
        private final @NotNull Map<String, List<UploadedFile>> files = new LinkedHashMap<>();

        private @NotNull Stage stage = Stage.SEEKING_PART;
        private int scanFrom;
        private int contentStart = -1;
        private @Nullable String currentName;
        private @Nullable String currentFileName;
        private @Nullable String currentContentType;

        private StreamingRun(
                byte @NotNull [] openDelimiter, long maxFileBytes, long maxRequestBytes) {
            this.openDelimiter = openDelimiter;
            this.maxFileBytes = maxFileBytes;
            this.maxRequestBytes = maxRequestBytes;
        }

        private @NotNull MultipartFormData run(@NotNull InputStream body) {
            byte[] chunk = new byte[READ_CHUNK_SIZE];
            long totalRead = 0;
            try {
                while (stage != Stage.DONE) {
                    int read = body.read(chunk);
                    boolean eof = read < 0;
                    if (!eof) {
                        totalRead += read;
                        if (totalRead > maxRequestBytes) {
                            throw new KekropPayloadTooLargeException(
                                    "Request body exceeds the configured per-request upload limit of "
                                            + maxRequestBytes
                                            + " bytes.");
                        }
                        acc.append(chunk, read);
                    }

                    drainAsFarAsPossible();

                    if (eof && stage != Stage.DONE) {
                        throw new KekropMultipartParseException(
                                "The multipart body ended before its own boundary framing completed.");
                    }
                }
            } catch (IOException e) {
                // A read below the minimum request data rate (WEB-CORE-BODY-6) is a slow client,
                // not a broken
                // body: it must reach the dispatcher as the 408 it is, so it is rethrown as an
                // UncheckedIOException (the cause chain keeps it recognisable) instead of becoming
                // the 400
                // below. Any other failure (an idle timeout included) stays a 400.
                if (KekropBodyRateTooLowException.isCausedBy(e)) {
                    throw new UncheckedIOException(e);
                }
                throw new KekropMultipartParseException(
                        "Failed to read the multipart request body.", e);
            }
            return new MultipartFormData(freezeValues(fields), freezeValues(files));
        }

        /**
         * Advances {@link #stage} as many times as the CURRENTLY accumulated bytes allow, stopping only
         * once no further progress is possible without more input (or {@link Stage#DONE} is reached).
         */
        private void drainAsFarAsPossible() {
            boolean progressed = true;
            while (progressed) {
                progressed =
                        switch (stage) {
                            case SEEKING_PART -> seekPart();
                            case HEADERS -> readHeaders();
                            case BODY -> readBody();
                            case DONE -> false;
                        };
            }
        }

        private boolean seekPart() {
            int p = acc.indexOf(openDelimiter, scanFrom);
            if (p < 0) {
                scanFrom = Math.max(0, acc.size() - openDelimiter.length + 1);
                return false;
            }
            int afterDelimiter = p + openDelimiter.length;
            if (acc.size() < afterDelimiter + 2) {
                // The delimiter itself matched, but not enough trailing bytes have arrived yet to
                // tell a
                // terminal boundary ("--") apart from an ordinary part opener ("\r\n") - wait for
                // more.
                scanFrom = p;
                return false;
            }
            if (acc.get(afterDelimiter) == '-' && acc.get(afterDelimiter + 1) == '-') {
                stage = Stage.DONE;
                return true;
            }
            int headerStart = skipLineBreak(acc, afterDelimiter);
            acc.discard(headerStart);
            scanFrom = 0;
            stage = Stage.HEADERS;
            return true;
        }

        private boolean readHeaders() {
            int sep = acc.indexOf(HEADER_BODY_SEPARATOR, scanFrom);
            if (sep < 0) {
                scanFrom = Math.max(0, acc.size() - HEADER_BODY_SEPARATOR.length + 1);
                return false;
            }
            PartHeaders headers = PartHeaders.parse(acc.utf8(0, sep));
            currentName = headers.name();
            currentFileName = headers.fileName();
            currentContentType = headers.contentType();
            int bodyStart = sep + HEADER_BODY_SEPARATOR.length;
            acc.discard(bodyStart);
            contentStart = 0;
            scanFrom = 0;
            stage = Stage.BODY;
            return true;
        }

        private boolean readBody() {
            int p = acc.indexOf(openDelimiter, Math.max(scanFrom, contentStart));
            if (p >= 0) {
                int contentEnd = stripTrailingLineBreak(acc, contentStart, p);
                int contentLength = contentEnd - contentStart;
                if (currentFileName != null && contentLength > maxFileBytes) {
                    throw tooLarge(currentFileName, contentLength, false);
                }
                byte[] content = acc.copyRange(contentStart, contentEnd);
                storePart(content);
                acc.discard(p);
                scanFrom = 0;
                contentStart = -1;
                currentName = null;
                currentFileName = null;
                currentContentType = null;
                stage = Stage.SEEKING_PART;
                return true;
            }
            // The terminating boundary has not arrived yet. Everything from contentStart to the
            // current
            // end of the buffer is, at minimum, real content - it can only grow once more bytes
            // arrive,
            // never shrink - so if that LOWER BOUND already exceeds the per-file limit, the true
            // content
            // can only be larger still: failing now is safe (no false positive is possible) and is
            // the
            // whole point of the hard limit, which must stop the exhaustion before the terminator
            // ever arrives, not merely once it does. The margin below
            // (openDelimiter.length + 2) covers the one case where the accumulator's own tail is
            // not yet
            // real content but the START of a still-unconfirmed boundary/CRLF sequence.
            if (currentFileName != null) {
                long accumulatedSoFar = acc.size() - (long) contentStart;
                if (accumulatedSoFar > maxFileBytes + openDelimiter.length + 2) {
                    throw tooLarge(currentFileName, accumulatedSoFar, true);
                }
            }
            scanFrom = Math.max(scanFrom, acc.size() - openDelimiter.length + 1);
            return false;
        }

        private @NotNull KekropPayloadTooLargeException tooLarge(
                @NotNull String fileName, long observedBytes, boolean lowerBoundOnly) {
            String size =
                    lowerBoundOnly
                            ? "at least " + observedBytes + " bytes so far"
                            : observedBytes + " bytes";
            return new KekropPayloadTooLargeException(
                    "Uploaded file '"
                            + fileName
                            + "' ("
                            + size
                            + ") exceeds the configured per-file upload limit of "
                            + maxFileBytes
                            + " bytes.");
        }

        private void storePart(byte @NotNull [] content) {
            String name = Objects.requireNonNull(currentName);
            if (currentFileName != null) {
                String contentType =
                        currentContentType == null ? DEFAULT_FILE_CONTENT_TYPE : currentContentType;
                files.computeIfAbsent(name, ignored -> new ArrayList<>())
                        .add(new KekropUploadedFile(currentFileName, contentType, content));
            } else {
                fields.computeIfAbsent(name, ignored -> new ArrayList<>())
                        .add(new String(content, StandardCharsets.UTF_8));
            }
        }
    }

    private static <V> @NotNull Map<String, List<V>> freezeValues(
            @NotNull Map<String, List<V>> source) {
        Map<String, List<V>> frozen = new LinkedHashMap<>();
        source.forEach((name, values) -> frozen.put(name, List.copyOf(values)));
        return Map.copyOf(frozen);
    }

    private static int skipLineBreak(@NotNull ByteAccumulator acc, int pos) {
        int limit = acc.size();
        if (pos + 1 < limit && acc.get(pos) == '\r' && acc.get(pos + 1) == '\n') {
            return pos + 2;
        }
        if (pos < limit && acc.get(pos) == '\n') {
            return pos + 1;
        }
        return pos;
    }

    private static int stripTrailingLineBreak(@NotNull ByteAccumulator acc, int start, int end) {
        int newEnd = end;
        if (newEnd - 1 >= start && acc.get(newEnd - 1) == '\n') {
            newEnd -= 1;
            if (newEnd - 1 >= start && acc.get(newEnd - 1) == '\r') {
                newEnd -= 1;
            }
        }
        return newEnd;
    }

    /**
     * A single-owner, growable byte buffer supporting the three operations {@link StreamingRun} needs:
     * append incoming bytes, search for a fixed pattern from a given offset, and discard a processed
     * prefix (shifting the remainder down to index {@code 0}) so memory is bounded by the CURRENT part
     * being decoded, never by everything read so far. Not thread-safe, and not meant to be — exactly one
     * {@link StreamingRun} ever touches one instance.
     */
    private static final class ByteAccumulator {

        private byte @NotNull [] buf = new byte[READ_CHUNK_SIZE];
        private int size;

        void append(byte @NotNull [] src, int len) {
            ensureCapacity(size + len);
            System.arraycopy(src, 0, buf, size, len);
            size += len;
        }

        int size() {
            return size;
        }

        byte get(int i) {
            return buf[i];
        }

        int indexOf(byte @NotNull [] pattern, int fromIndex) {
            int last = size - pattern.length;
            outer:
            for (int i = Math.max(fromIndex, 0); i <= last; i++) {
                for (int j = 0; j < pattern.length; j++) {
                    if (buf[i + j] != pattern[j]) {
                        continue outer;
                    }
                }
                return i;
            }
            return -1;
        }

        // 'from' mirrors the general two-argument range shape this accumulator's sibling utf8(from,
        // to)
        // already uses (and java.util.Arrays' own copyOfRange convention) - the sole current caller
        // always passing 0 is incidental, not a reason to narrow a general-purpose range accessor.
        @SuppressWarnings("SameParameterValue")
        byte @NotNull [] copyRange(int from, int to) {
            return Arrays.copyOfRange(buf, from, to);
        }

        // 'from' mirrors copyRange's own general two-argument range shape (and java.util.Arrays'
        // own
        // copyOfRange convention) - the sole current caller always passing 0 is incidental, not a
        // reason to narrow a general-purpose range accessor.
        @SuppressWarnings("SameParameterValue")
        @NotNull
        String utf8(int from, int to) {
            return new String(buf, from, to - from, StandardCharsets.UTF_8);
        }

        /** Discards bytes {@code [0, upTo)}, shifting the remainder down to index {@code 0}. */
        void discard(int upTo) {
            if (upTo <= 0) {
                return;
            }
            int remaining = size - upTo;
            System.arraycopy(buf, upTo, buf, 0, remaining);
            size = remaining;
        }

        private void ensureCapacity(int needed) {
            if (needed <= buf.length) {
                return;
            }
            int newCapacity = buf.length;
            while (newCapacity < needed) {
                newCapacity *= 2;
            }
            buf = Arrays.copyOf(buf, newCapacity);
        }
    }

    /**
     * One part's own {@code Content-Disposition}/{@code Content-Type} header values, decoded from its
     * header block.
     *
     * @param name        the part's own {@code name} parameter, never {@code null}
     * @param fileName    the part's own {@code filename} parameter, or {@code null} for an ordinary field
     * @param contentType the part's own declared {@code Content-Type}, or {@code null} if it carried none
     */
    private record PartHeaders(
            @NotNull String name, @Nullable String fileName, @Nullable String contentType) {

        private static @NotNull PartHeaders parse(@NotNull String headerText) {
            String name = null;
            String fileName = null;
            String contentType = null;
            for (String line : headerText.split("\r\n")) {
                if (line.isBlank()) {
                    continue;
                }
                int colon = line.indexOf(':');
                if (colon < 0) {
                    continue;
                }
                String headerName = line.substring(0, colon).trim();
                String headerValue = line.substring(colon + 1).trim();
                if (headerName.equalsIgnoreCase("Content-Disposition")) {
                    Map<String, String> params = parseDispositionParams(headerValue);
                    name = params.get("name");
                    fileName = params.get("filename");
                } else if (headerName.equalsIgnoreCase("Content-Type")) {
                    contentType = headerValue;
                }
            }
            if (name == null) {
                throw new KekropMultipartParseException(
                        "A multipart part carries no Content-Disposition 'name' parameter.");
            }
            return new PartHeaders(name, fileName, contentType);
        }

        private static @NotNull Map<String, String> parseDispositionParams(@NotNull String value) {
            Map<String, String> params = new LinkedHashMap<>();
            String[] segments = value.split(";");
            for (int i = 1; i < segments.length; i++) {
                String segment = segments[i].trim();
                int eq = segment.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                String key = segment.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                String rawValue = segment.substring(eq + 1).trim();
                params.put(key, unquote(rawValue));
            }
            return params;
        }
    }
}
