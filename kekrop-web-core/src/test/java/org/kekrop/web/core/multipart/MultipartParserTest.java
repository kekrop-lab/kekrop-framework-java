package org.kekrop.web.core.multipart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeoutException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.UploadedFile;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * Bucket-A oracle for {@link MultipartParser}, over hand-built raw {@code multipart/form-data} bodies —
 * no live server involved (the pure-parsing/no-classpath-needed discipline
 * {@code WEB-CORE-TESTING-1} already applies to {@code FragmentMerger}'s own test suite).
 *
 * <p>Pins {@code WEB-CORE-MULTIPART-1}, {@code WEB-CORE-MULTIPART-2}, {@code WEB-CORE-MULTIPART-3}, {@code WEB-CORE-MULTIPART-4}, {@code WEB-CORE-MULTIPART-5}, {@code WEB-CORE-BODY-6}.
 */
@DisplayName("MultipartParser")
class MultipartParserTest {

    private static final @NotNull String BOUNDARY = "TestBoundary123";

    private static @NotNull KekropWebConfig config(long maxFileBytes, long maxRequestBytes) {
        return KekropWebConfig.builder()
                .port(0)
                .maxUploadSizePerFileBytes(maxFileBytes)
                .maxUploadSizePerRequestBytes(maxRequestBytes)
                .build();
    }

    private static @NotNull KekropWebConfig defaultConfig() {
        return config(
                KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES,
                KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES);
    }

    private static @NotNull String contentTypeHeader() {
        return "multipart/form-data; boundary=" + BOUNDARY;
    }

    /**
     * Builds a raw {@code multipart/form-data} body from a flat list of parts, each either a text field
     * ({@code field(name, value)}) or a file part ({@code file(name, fileName, contentType, bytes)}).
     */
    private static byte @NotNull [] body(@NotNull String @NotNull ... parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            out.append("--").append(BOUNDARY).append("\r\n").append(part).append("\r\n");
        }
        out.append("--").append(BOUNDARY).append("--\r\n");
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static @NotNull String field(@NotNull String name, @NotNull String value) {
        return "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value;
    }

    private static @NotNull String file(
            @NotNull String name,
            @NotNull String fileName,
            @NotNull String contentType,
            @NotNull String content) {
        return "Content-Disposition: form-data; name=\""
                + name
                + "\"; filename=\""
                + fileName
                + "\"\r\n"
                + "Content-Type: "
                + contentType
                + "\r\n\r\n"
                + content;
    }

    @Test
    @DisplayName("parses one text field and one file part")
    void parsesOneFieldAndOneFile() throws Exception {
        byte[] raw =
                body(
                        field("title", "hello world"),
                        file("upload", "report.pdf", "application/pdf", "pdf-bytes"));

        MultipartFormData parsed =
                MultipartParser.parse(
                        contentTypeHeader(), new ByteArrayInputStream(raw), defaultConfig());

        assertThat(parsed.field("title")).isEqualTo("hello world");
        UploadedFile uploaded = parsed.file("upload");
        assertThat(uploaded).isNotNull();
        assertThat(uploaded.fileName()).isEqualTo("report.pdf");
        assertThat(uploaded.contentType()).isEqualTo("application/pdf");
        assertThat(uploaded.size()).isEqualTo("pdf-bytes".getBytes(StandardCharsets.UTF_8).length);
        try (InputStream content = uploaded.content()) {
            assertThat(new String(content.readAllBytes(), StandardCharsets.UTF_8))
                    .isEqualTo("pdf-bytes");
        }
    }

    @Test
    @DisplayName("several parts sharing one name are collected as a list, in arrival order")
    void repeatedNameCollectsAList() {
        byte[] raw =
                body(
                        file("photos", "a.jpg", "image/jpeg", "aaa"),
                        file("photos", "b.jpg", "image/jpeg", "bb"));

        MultipartFormData parsed =
                MultipartParser.parse(
                        contentTypeHeader(), new ByteArrayInputStream(raw), defaultConfig());

        List<UploadedFile> files = parsed.files("photos");
        assertThat(files).hasSize(2);
        assertThat(files.get(0).fileName()).isEqualTo("a.jpg");
        assertThat(files.get(1).fileName()).isEqualTo("b.jpg");
    }

    @Test
    @DisplayName("a file part with no declared Content-Type defaults to application/octet-stream")
    void fileWithNoContentTypeDefaults() {
        String part =
                "Content-Disposition: form-data; name=\"upload\"; filename=\"data.bin\"\r\n\r\nbytes";
        byte[] raw = body(part);

        MultipartFormData parsed =
                MultipartParser.parse(
                        contentTypeHeader(), new ByteArrayInputStream(raw), defaultConfig());

        assertThat(
                        Objects.requireNonNull(parsed.file("upload"), "upload part must be present")
                                .contentType())
                .isEqualTo("application/octet-stream");
    }

    @Test
    @DisplayName("a missing field/file returns null/empty, never throws")
    void absentNameIsNullOrEmpty() {
        byte[] raw = body(field("title", "x"));

        MultipartFormData parsed =
                MultipartParser.parse(
                        contentTypeHeader(), new ByteArrayInputStream(raw), defaultConfig());

        assertThat(parsed.field("missing")).isNull();
        assertThat(parsed.fields("missing")).isEmpty();
        assertThat(parsed.file("missing")).isNull();
        assertThat(parsed.files("missing")).isEmpty();
    }

    @Test
    @DisplayName("a non-multipart Content-Type is a 415, not a 400")
    void wrongContentTypeIs415() {
        InputStream body = new ByteArrayInputStream(new byte[0]);

        assertThatThrownBy(() -> MultipartParser.parse("application/json", body, defaultConfig()))
                .isInstanceOf(KekropUnsupportedMediaTypeException.class)
                .hasMessageContaining("application/json");
    }

    @Test
    @DisplayName("a missing Content-Type header is a 415")
    void missingContentTypeIs415() {
        InputStream body = new ByteArrayInputStream(new byte[0]);

        assertThatThrownBy(() -> MultipartParser.parse(null, body, defaultConfig()))
                .isInstanceOf(KekropUnsupportedMediaTypeException.class);
    }

    @Test
    @DisplayName("multipart/form-data with no boundary parameter is a 415")
    void missingBoundaryParameterIs415() {
        InputStream body = new ByteArrayInputStream(new byte[0]);

        assertThatThrownBy(
                        () -> MultipartParser.parse("multipart/form-data", body, defaultConfig()))
                .isInstanceOf(KekropUnsupportedMediaTypeException.class);
    }

    @Test
    @DisplayName("a body with no boundary occurrence at all is a 400, not a 415")
    void bodyWithNoBoundaryOccurrenceIs400() {
        InputStream body =
                new ByteArrayInputStream("not multipart at all".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> MultipartParser.parse(contentTypeHeader(), body, defaultConfig()))
                .isInstanceOf(KekropMultipartParseException.class);
    }

    @Test
    @DisplayName("a part with no Content-Disposition 'name' parameter is a 400")
    void partWithNoNameIs400() {
        byte[] raw = body("Content-Type: text/plain\r\n\r\nvalue");

        assertThatThrownBy(() ->
                        MultipartParser.parse(
                                contentTypeHeader(),
                                new ByteArrayInputStream(raw),
                                defaultConfig()))
                .isInstanceOf(KekropMultipartParseException.class);
    }

    @Test
    @DisplayName("an uploaded file over the per-file limit is a 413, not a 400")
    void fileOverPerFileLimitIs413() {
        byte[] raw = body(file("upload", "big.bin", "application/octet-stream", "0123456789"));

        assertThatThrownBy(() ->
                        MultipartParser.parse(
                                contentTypeHeader(),
                                new ByteArrayInputStream(raw),
                                config(
                                        5,
                                        KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES)))
                .isInstanceOf(KekropPayloadTooLargeException.class)
                .hasMessageContaining("big.bin");
    }

    @Test
    @DisplayName(
            "the per-file limit fires while streaming, not after the whole (much larger) request "
                    + "has already been read")
    void fileOverPerFileLimitFailsWithoutReadingTheWholeBody() {
        // A file far larger than the per-file limit, but comfortably under the per-request limit -
        // a
        // parser that buffers the whole request before ever checking the per-file limit (the defect
        // this
        // test exists to catch) would read this file's content in full before rejecting it; a
        // parser
        // that checks incrementally, as the hard limit requires, rejects it after at most a
        // few read chunks past the per-file limit, never anywhere close to the file's own real
        // size.
        char[] filler = new char[200_000];
        java.util.Arrays.fill(filler, 'x');
        byte[] raw =
                body(file("upload", "big.bin", "application/octet-stream", new String(filler)));
        CountingInputStream counting = new CountingInputStream(new ByteArrayInputStream(raw));
        long maxFileBytes = 1000;

        assertThatThrownBy(() ->
                        MultipartParser.parse(
                                contentTypeHeader(), counting, config(maxFileBytes, 1_000_000)))
                .isInstanceOf(KekropPayloadTooLargeException.class)
                .hasMessageContaining("big.bin");

        // The whole body is >200,000 bytes; a streaming implementation fails within a couple of 8
        // KiB
        // read chunks past the 1000-byte per-file limit, never anywhere near the file's own true
        // size.
        assertThat(counting.bytesRead()).isLessThan(20_000L);
        assertThat((long) raw.length).isGreaterThan(200_000L);
    }

    /**
     * Counts the bytes actually returned by a delegate stream, so a test can assert on how MUCH was read
     * before a failure — not merely that the failure happened — the only way to distinguish a parser that
     * fails while streaming from one that buffers everything first and checks afterward.
     */
    private static final class CountingInputStream extends InputStream {

        private final @NotNull InputStream delegate;
        private long bytesRead;

        private CountingInputStream(@NotNull InputStream delegate) {
            this.delegate = delegate;
        }

        @Override
        public int read() throws IOException {
            int b = delegate.read();
            if (b != -1) {
                bytesRead++;
            }
            return b;
        }

        @Override
        public int read(byte @NotNull [] b, int off, int len) throws IOException {
            int n = delegate.read(b, off, len);
            if (n > 0) {
                bytesRead += n;
            }
            return n;
        }

        long bytesRead() {
            return bytesRead;
        }
    }

    @Test
    @DisplayName(
            "a whole request over the per-request limit is a 413, before it is ever fully buffered")
    void requestOverPerRequestLimitIs413() {
        byte[] raw = body(field("title", "0123456789"));

        assertThatThrownBy(() ->
                        MultipartParser.parse(
                                contentTypeHeader(), new ByteArrayInputStream(raw), config(5, 5)))
                .isInstanceOf(KekropPayloadTooLargeException.class);
    }

    @Test
    @DisplayName(
            "an empty boundary parameter is a 415, a quoted boundary and any media-type case are accepted")
    void boundaryAndMediaTypeVariants() {
        byte[] raw = body(field("title", "x"));

        assertThatThrownBy(() ->
                        MultipartParser.parse(
                                "multipart/form-data; boundary=",
                                new ByteArrayInputStream(raw),
                                defaultConfig()))
                .isInstanceOf(KekropUnsupportedMediaTypeException.class);
        assertThat(
                        MultipartParser.parse(
                                        "multipart/form-data; boundary=\"" + BOUNDARY + "\"",
                                        new ByteArrayInputStream(raw),
                                        defaultConfig())
                                .field("title"))
                .isEqualTo("x");
        assertThat(
                        MultipartParser.parse(
                                        "Multipart/Form-Data; boundary=" + BOUNDARY,
                                        new ByteArrayInputStream(raw),
                                        defaultConfig())
                                .field("title"))
                .isEqualTo("x");
    }

    @Test
    @DisplayName("a null body or a null config is a NullPointerException")
    @SuppressWarnings("DataFlowIssue")
    void nullArguments() {
        assertThatThrownBy(() -> MultipartParser.parse(contentTypeHeader(), null, defaultConfig()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() ->
                        MultipartParser.parse(
                                contentTypeHeader(), new ByteArrayInputStream(new byte[0]), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a body that ends before the closing boundary is a 400")
    void truncatedBodyIs400() {
        byte[] raw =
                ("--"
                                + BOUNDARY
                                + "\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nvalue\r\n")
                        .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() ->
                        MultipartParser.parse(
                                contentTypeHeader(),
                                new ByteArrayInputStream(raw),
                                defaultConfig()))
                .isInstanceOf(KekropMultipartParseException.class);
    }

    @Test
    @DisplayName("a failing stream is a 400 carrying the IOException as the cause")
    void unreadableStreamIs400WithTheCause() throws IOException {
        IOException failure = new IOException("connection reset");
        try (InputStream broken =
                new InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw failure;
                    }

                    @Override
                    public int read(byte @NotNull [] b, int off, int len) throws IOException {
                        throw failure;
                    }
                }) {
            assertThatThrownBy(() ->
                            MultipartParser.parse(contentTypeHeader(), broken, defaultConfig()))
                    .isInstanceOf(KekropMultipartParseException.class)
                    .hasCause(failure);
        }
    }

    /** A body stream whose every read fails with the given exception. */
    private static @NotNull InputStream failingWith(@NotNull IOException failure) {
        return new InputStream() {
            @Override
            public int read() throws IOException {
                throw failure;
            }

            @Override
            public int read(byte @NotNull [] b, int off, int len) throws IOException {
                throw failure;
            }
        };
    }

    @Test
    @DisplayName(
            "WEB-CORE-BODY-6: a read failure caused by KekropBodyRateTooLowException is rethrown "
                    + "unwrapped, not turned into the 400 parse exception")
    void rateTooLowReadFailureIsRethrownNotWrappedInto400() throws IOException {
        KekropBodyRateTooLowException rate =
                new KekropBodyRateTooLowException("rate below the minimum");
        IOException failure = new IOException("read failed", rate);
        try (InputStream broken = failingWith(failure)) {
            assertThatThrownBy(() ->
                            MultipartParser.parse(contentTypeHeader(), broken, defaultConfig()))
                    .isInstanceOf(UncheckedIOException.class)
                    .isNotInstanceOf(KekropMultipartParseException.class)
                    .hasCause(failure)
                    .satisfies(thrown ->
                            assertThat(KekropBodyRateTooLowException.isCausedBy(thrown)).isTrue());
        }
    }

    @Test
    @DisplayName(
            "WEB-CORE-MULTIPART-2: a read failure caused by a plain TimeoutException stays the 400 "
                    + "parse exception")
    void otherTimeoutReadFailureStaysThe400ParseFailure() throws IOException {
        IOException failure = new IOException("idle timeout", new TimeoutException("idle"));
        try (InputStream broken = failingWith(failure)) {
            assertThatThrownBy(() ->
                            MultipartParser.parse(contentTypeHeader(), broken, defaultConfig()))
                    .isInstanceOf(KekropMultipartParseException.class)
                    .hasCause(failure);
        }
    }

    @Test
    @DisplayName(
            "the per-request limit fires while streaming, and a body exactly at the limit is accepted")
    void perRequestLimitIsStreamingAndInclusive() {
        String[] parts = new String[30];
        for (int i = 0; i < parts.length; i++) {
            parts[i] = field("f" + i, "y".repeat(10_000));
        }
        byte[] big = body(parts);
        CountingInputStream counting = new CountingInputStream(new ByteArrayInputStream(big));

        assertThatThrownBy(() ->
                        MultipartParser.parse(contentTypeHeader(), counting, config(1000, 50_000)))
                .isInstanceOf(KekropPayloadTooLargeException.class);
        assertThat(counting.bytesRead()).isLessThan(100_000L);
        assertThat((long) big.length).isGreaterThan(250_000L);

        byte[] small = body(field("title", "0123456789"));
        assertThat(
                        MultipartParser.parse(
                                        contentTypeHeader(),
                                        new ByteArrayInputStream(small),
                                        config(10, small.length))
                                .field("title"))
                .isEqualTo("0123456789");
        assertThatThrownBy(() ->
                        MultipartParser.parse(
                                contentTypeHeader(),
                                new ByteArrayInputStream(small),
                                config(10, small.length - 1)))
                .isInstanceOf(KekropPayloadTooLargeException.class);
    }

    @Test
    @DisplayName("text fields are UTF-8, arrive in order, and the returned lists are immutable")
    void textFieldsAreUtf8AndImmutable() {
        byte[] raw = body(field("title", "héllo wörld ✓"), field("tag", "a"), field("tag", "b"));

        MultipartFormData parsed =
                MultipartParser.parse(
                        contentTypeHeader(), new ByteArrayInputStream(raw), defaultConfig());

        assertThat(parsed.field("title")).isEqualTo("héllo wörld ✓");
        assertThat(parsed.field("tag")).isEqualTo("a");
        assertThat(parsed.fields("tag")).containsExactly("a", "b").isUnmodifiable();
        assertThat(parsed.files("none")).isUnmodifiable();
    }

    @Test
    @DisplayName("a null name is a NullPointerException on every accessor")
    @SuppressWarnings("DataFlowIssue")
    void nullNames() {
        MultipartFormData parsed =
                MultipartParser.parse(
                        contentTypeHeader(),
                        new ByteArrayInputStream(body(field("a", "b"))),
                        defaultConfig());

        assertThatThrownBy(() -> parsed.field(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> parsed.fields(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> parsed.file(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> parsed.files(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "content() opens a fresh stream over the same bytes on every call; the implementation is not public")
    void contentOpensAFreshStreamEachTime() throws IOException {
        byte[] raw = body(file("upload", "r.txt", "text/plain", "pdf-bytes"));
        UploadedFile uploaded =
                Objects.requireNonNull(
                        MultipartParser.parse(
                                        contentTypeHeader(),
                                        new ByteArrayInputStream(raw),
                                        defaultConfig())
                                .file("upload"));

        try (InputStream first = uploaded.content();
                InputStream second = uploaded.content();
                InputStream third = uploaded.content()) {
            assertThat(second).isNotSameAs(first);
            assertThat(first.readAllBytes())
                    .isEqualTo("pdf-bytes".getBytes(StandardCharsets.UTF_8));
            assertThat(second.readAllBytes())
                    .isEqualTo("pdf-bytes".getBytes(StandardCharsets.UTF_8));
            assertThat(third.readAllBytes())
                    .isEqualTo("pdf-bytes".getBytes(StandardCharsets.UTF_8));
        }
        assertThat(java.lang.reflect.Modifier.isPublic(uploaded.getClass().getModifiers()))
                .isFalse();
    }
}
