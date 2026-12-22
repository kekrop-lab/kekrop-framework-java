package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.kekrop.web.DownloadFile;
import org.kekrop.web.ResponseCookie;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.problem.ProblemDetails;

/**
 * Happy-path coverage for {@link KekropWebResponse} — constructed with capturing lambdas instead of a
 * live Jetty response/callback (see the class's own Javadoc for why it holds no Jetty type at all).
 *
 * <p>Pins {@code WEB-CORE-REQUEST-3}, {@code WEB-CORE-REQUEST-4}, {@code WEB-CORE-REQUEST-5}, {@code WEB-CORE-REQUEST-6}, {@code WEB-CORE-REQUEST-7}.
 */
class KekropWebResponseTest {

    private record Recorded(
            AtomicInteger status,
            Map<String, String> headers,
            List<ResponseCookie> cookies,
            AtomicReference<byte[]> body,
            AtomicReference<InputStream> streamedBody) {}

    private static Recorded newRecordingResponse(AtomicReference<KekropWebResponse> out) {
        AtomicInteger status = new AtomicInteger(-1);
        Map<String, String> headers = new LinkedHashMap<>();
        List<ResponseCookie> cookies = new ArrayList<>();
        AtomicReference<byte[]> body = new AtomicReference<>();
        AtomicReference<InputStream> streamedBody = new AtomicReference<>();
        KekropWebResponse response =
                new KekropWebResponse(
                        status::set, headers::put, cookies::add, body::set, streamedBody::set);
        out.set(response);
        return new Recorded(status, headers, cookies, body, streamedBody);
    }

    @Test
    void writeJsonSetsContentTypeAndSerializesTheBody() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        Recorded recorded = newRecordingResponse(ref);

        ref.get().status(200);
        ref.get().writeJson(Map.of("hello", "world"));

        assertThat(recorded.status().get()).isEqualTo(200);
        assertThat(recorded.headers())
                .containsEntry("Content-Type", "application/json; charset=UTF-8");
        assertThat(new String(recorded.body().get()))
                .isEqualTo(KekropJson.writeValueAsString(Map.of("hello", "world")));
    }

    @Test
    void writeProblemSetsStatusFromTheProblemItself() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        Recorded recorded = newRecordingResponse(ref);

        ref.get().writeProblem(ProblemDetails.notFound("no such thing"));

        assertThat(recorded.status().get()).isEqualTo(404);
        assertThat(recorded.headers())
                .containsEntry("Content-Type", "application/problem+json; charset=UTF-8");
        assertThat(new String(recorded.body().get()))
                .isEqualTo(KekropJson.writeValueAsString(ProblemDetails.notFound("no such thing")));
    }

    @Test
    void writeEmptySendsNoBody() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        Recorded recorded = newRecordingResponse(ref);

        ref.get().status(204);
        ref.get().writeEmpty();

        assertThat(recorded.status().get()).isEqualTo(204);
        assertThat(recorded.body().get()).isEmpty();
    }

    @Test
    void writeRawJsonSetsContentTypeAndWritesTheBytesVerbatimWithNoSerialization() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        Recorded recorded = newRecordingResponse(ref);
        // Deliberately NOT valid JSON, and deliberately NOT what KekropJson.writeValueAsBytes(...)
        // would
        // ever produce for any value - proving this write method never routes through KekropJson at
        // all:
        // if it did, this exact byte sequence could never come back out unmodified.
        byte[] rawBytes = "not-json-but-still-written-verbatim".getBytes();

        ref.get().status(200);
        ref.get().writeRawJson(rawBytes);

        assertThat(recorded.status().get()).isEqualTo(200);
        assertThat(recorded.headers())
                .containsEntry("Content-Type", "application/json; charset=UTF-8");
        assertThat(recorded.body().get()).isEqualTo(rawBytes);
    }

    @Test
    void aSecondWriteAfterWriteRawJsonThrows() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        newRecordingResponse(ref);
        ref.get().writeRawJson("{}".getBytes());

        assertThatThrownBy(ref.get()::writeEmpty).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void cookieDelegatesToTheCookieWriter() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        Recorded recorded = newRecordingResponse(ref);
        ResponseCookie cookie = ResponseCookie.builder("session", "abc").build();

        ref.get().cookie(cookie);
        ref.get().writeEmpty();

        assertThat(recorded.cookies()).containsExactly(cookie);
    }

    @Test
    void aSecondWriteAfterTheFirstThrows() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        newRecordingResponse(ref);
        ref.get().writeEmpty();

        assertThatThrownBy(() -> ref.get().writeEmpty()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void isWrittenReflectsWhetherAWriteMethodHasRun() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        newRecordingResponse(ref);

        assertThat(ref.get().isWritten()).isFalse();
        ref.get().writeEmpty();
        assertThat(ref.get().isWritten()).isTrue();
    }

    @Test
    void writeDownloadSetsContentTypeDispositionAndLengthThenStreamsTheContent() throws Exception {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        Recorded recorded = newRecordingResponse(ref);
        byte[] bytes = "report contents".getBytes();
        DownloadFile file =
                DownloadFile.of(
                        "report.pdf",
                        "application/pdf",
                        bytes.length,
                        new ByteArrayInputStream(bytes));

        ref.get().writeDownload(file);

        assertThat(recorded.headers()).containsEntry("Content-Type", "application/pdf");
        assertThat(recorded.headers())
                .containsEntry("Content-Disposition", "attachment; filename=\"report.pdf\"");
        assertThat(recorded.headers())
                .containsEntry("Content-Length", String.valueOf(bytes.length));
        assertThat(recorded.streamedBody().get().readAllBytes()).isEqualTo(bytes);
        assertThat(ref.get().isWritten()).isTrue();
    }

    @Test
    void writeDownloadOmitsContentLengthWhenSizeIsUnknown() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        Recorded recorded = newRecordingResponse(ref);
        DownloadFile file =
                DownloadFile.of(
                        "f", "application/octet-stream", -1, new ByteArrayInputStream(new byte[0]));

        ref.get().writeDownload(file);

        assertThat(recorded.headers()).doesNotContainKey("Content-Length");
    }

    @Test
    void writeDownloadEscapesAQuoteOrBackslashInTheFileName() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        Recorded recorded = newRecordingResponse(ref);
        DownloadFile file =
                DownloadFile.of(
                        "weird\"name\\.txt",
                        "text/plain",
                        0,
                        new ByteArrayInputStream(new byte[0]));

        ref.get().writeDownload(file);

        assertThat(recorded.headers())
                .containsEntry(
                        "Content-Disposition", "attachment; filename=\"weird\\\"name\\\\.txt\"");
    }

    @Test
    void aSecondWriteAfterWriteDownloadThrows() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        newRecordingResponse(ref);
        ref.get()
                .writeDownload(
                        DownloadFile.of(
                                "f", "text/plain", 0, new ByteArrayInputStream(new byte[0])));

        assertThatThrownBy(ref.get()::writeEmpty).isInstanceOf(IllegalStateException.class);
    }

    private static final class SelfReferencing {
        @SuppressWarnings("unused")
        public SelfReferencing self;
    }

    @Test
    @SuppressWarnings("DataFlowIssue")
    void writeJsonRejectsNullAndAFailedSerializationWritesNothingAndLeavesTheResponseWritable() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        Recorded recorded = newRecordingResponse(ref);
        SelfReferencing cyclic = new SelfReferencing();
        cyclic.self = cyclic;

        assertThatThrownBy(() -> ref.get().writeJson(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ref.get().writeJson(cyclic))
                .isInstanceOf(org.kekrop.web.core.json.KekropJsonWriteException.class);

        assertThat(recorded.body().get()).isNull();
        assertThat(ref.get().isWritten()).isFalse();
        ref.get().writeEmpty();
        assertThat(ref.get().isWritten()).isTrue();
    }

    @Test
    @SuppressWarnings("DataFlowIssue")
    void writeRawJsonAndWriteDownloadRejectNull() {
        AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
        newRecordingResponse(ref);

        assertThatThrownBy(() -> ref.get().writeRawJson(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ref.get().writeDownload(null))
                .isInstanceOf(NullPointerException.class);
        assertThat(ref.get().isWritten()).isFalse();
    }

    @Test
    void anyWriteAfterAnyWriteFailsFastAndStatusHeaderAndCookieBeforeTheWriteDoNotCountAsAWrite() {
        List<java.util.function.Consumer<KekropWebResponse>> writes =
                List.of(
                        r -> r.writeJson(Map.of("a", "b")),
                        r -> r.writeProblem(ProblemDetails.notFound("x")),
                        KekropWebResponse::writeEmpty,
                        r -> r.writeRawJson("{}".getBytes()),
                        r ->
                                r.writeDownload(
                                        DownloadFile.of(
                                                "f",
                                                "text/plain",
                                                0,
                                                new ByteArrayInputStream(new byte[0]))));

        for (java.util.function.Consumer<KekropWebResponse> first : writes) {
            for (java.util.function.Consumer<KekropWebResponse> second : writes) {
                AtomicReference<KekropWebResponse> ref = new AtomicReference<>();
                newRecordingResponse(ref);
                ref.get().status(200);
                ref.get().header("X-A", "b");
                ref.get().cookie(ResponseCookie.builder("c", "v").build());
                assertThat(ref.get().isWritten()).isFalse();

                first.accept(ref.get());

                assertThatThrownBy(() -> second.accept(ref.get()))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("a response may only be written once");
            }
        }
    }

    @Test
    void writeDownloadSetsTheHeadersBeforeTheStreamIsTouched() {
        Map<String, String> headers = new LinkedHashMap<>();
        Map<String, String> atSinkTime = new LinkedHashMap<>();
        KekropWebResponse response =
                new KekropWebResponse(
                        code -> {},
                        headers::put,
                        cookie -> {},
                        body -> {},
                        stream -> atSinkTime.putAll(headers));

        response.writeDownload(
                DownloadFile.of("f.txt", "text/plain", 3, new ByteArrayInputStream(new byte[3])));

        assertThat(atSinkTime)
                .containsEntry("Content-Type", "text/plain")
                .containsEntry("Content-Disposition", "attachment; filename=\"f.txt\"")
                .containsEntry("Content-Length", "3");
    }
}
