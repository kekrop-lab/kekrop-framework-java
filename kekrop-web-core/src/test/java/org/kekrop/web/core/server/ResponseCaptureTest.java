package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.DownloadFile;
import org.kekrop.web.ResponseCookie;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.problem.ProblemDetails;

/**
 * The capture behind an idempotent route: it hands out a {@link KekropWebResponse} that records what the
 * route writes and sends nothing. Plain unit tests, no server.
 */
// Pins WEB-CORE-CAPTURE-1
// Pins WEB-CORE-CAPTURE-2
// Pins WEB-CORE-CAPTURE-3
// Pins WEB-CORE-CAPTURE-4
@DisplayName("ResponseCapture")
class ResponseCaptureTest {

    @Test
    @DisplayName(
            "a JSON write is recorded as status, Content-Type and the serialized body, and nothing else")
    void jsonWriteIsRecorded() {
        ResponseCapture capture = new ResponseCapture();

        capture.response().status(201);
        capture.response().writeJson(Map.of("id", 7));

        assertThat(capture.status()).isEqualTo(201);
        assertThat(capture.headers()).containsOnlyKeys("Content-Type");
        assertThat(capture.headers().get("Content-Type"))
                .containsExactly("application/json; charset=UTF-8");
        assertThat(capture.body()).isEqualTo(KekropJson.writeValueAsString(Map.of("id", 7)));
    }

    @Test
    @DisplayName("a second write of any kind fails fast, as on the real response")
    void aSecondWriteFailsFast() {
        ResponseCapture capture = new ResponseCapture();
        capture.response().writeEmpty();

        assertThatThrownBy(() -> capture.response().writeJson(Map.of("a", 1)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> capture.response().writeEmpty())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() ->
                        capture.response().writeRawJson("{}".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> capture.response().writeProblem(ProblemDetails.notFound("x")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName(
            "a repeated header keeps every value in the order written and the names keep first-occurrence order")
    void repeatedHeadersKeepValuesAndNameOrder() {
        ResponseCapture capture = new ResponseCapture();
        KekropWebResponse response = capture.response();

        response.header("X-First", "a");
        response.header("X-Second", "b");
        response.header("X-First", "c");
        response.header("X-First", "a");
        response.writeEmpty();

        assertThat(List.copyOf(capture.headers().keySet())).containsExactly("X-First", "X-Second");
        assertThat(capture.headers().get("X-First")).containsExactly("a", "c", "a");
        assertThat(capture.headers().get("X-Second")).containsExactly("b");
    }

    @Test
    @DisplayName("names that differ only in case are collected under the first spelling")
    void namesDifferingInCaseCollectUnderTheFirstSpelling() {
        ResponseCapture capture = new ResponseCapture();

        capture.response().header("X-Trace", "one");
        capture.response().header("x-trace", "two");
        capture.response().writeEmpty();

        assertThat(capture.headers()).containsOnlyKeys("X-Trace");
        assertThat(capture.headers().get("X-Trace")).containsExactly("one", "two");
    }

    @Test
    @DisplayName("the captured header map is read-only")
    @SuppressWarnings(
            "DataFlowIssue") // the mutation is the point: the test asserts the captured headers are
    // immutable
    void theHeaderMapIsReadOnly() {
        ResponseCapture capture = new ResponseCapture();
        capture.response().header("X-A", "1");
        capture.response().writeEmpty();

        assertThatThrownBy(() -> capture.headers().put("X-B", List.of("2")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> capture.headers().get("X-A").add("3"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("the Content-Type every write method sets implicitly is in the captured headers")
    void implicitContentTypesAreCaptured() {
        ResponseCapture json = new ResponseCapture();
        json.response().writeRawJson("{}".getBytes(StandardCharsets.UTF_8));
        ResponseCapture problem = new ResponseCapture();
        problem.response().writeProblem(ProblemDetails.notFound("gone"));

        assertThat(json.headers().get("Content-Type"))
                .containsExactly("application/json; charset=UTF-8");
        assertThat(problem.headers().get("Content-Type"))
                .containsExactly("application/problem+json; charset=UTF-8");
    }

    @Test
    @DisplayName("a cookie is captured as a value under Set-Cookie, never in a separate collection")
    void aCookieIsCapturedAsASetCookieHeader() {
        ResponseCapture capture = new ResponseCapture();

        capture.response().cookie(ResponseCookie.builder("session", "abc").build());
        capture.response().cookie(ResponseCookie.builder("theme", "dark").build());
        capture.response().writeEmpty();

        assertThat(capture.headers()).containsKey("Set-Cookie");
        assertThat(capture.headers().get("Set-Cookie")).hasSize(2);
        assertThat(capture.headers().get("Set-Cookie").get(0)).startsWith("session=abc");
        assertThat(capture.headers().get("Set-Cookie").get(1)).startsWith("theme=dark");
    }

    @Test
    @DisplayName("the body is the UTF-8 text of the bytes a raw JSON write would have sent")
    void rawJsonBodyIsReadAsUtf8() {
        ResponseCapture capture = new ResponseCapture();

        capture.response().writeRawJson("{\"name\":\"Zoë 中\"}".getBytes(StandardCharsets.UTF_8));

        assertThat(capture.body()).isEqualTo("{\"name\":\"Zoë 中\"}");
    }

    @Test
    @DisplayName("a problem write records its own status and the serialized problem as the body")
    void problemWriteRecordsStatusAndBody() {
        ResponseCapture capture = new ResponseCapture();

        capture.response().writeProblem(ProblemDetails.notFound("no such order"));

        assertThat(capture.status()).isEqualTo(404);
        assertThat(capture.body())
                .isEqualTo(KekropJson.writeValueAsString(ProblemDetails.notFound("no such order")));
    }

    @Test
    @DisplayName("an empty write leaves the body null and keeps the status set before it")
    void emptyWriteLeavesNullBody() {
        ResponseCapture capture = new ResponseCapture();

        capture.response().status(204);
        capture.response().writeEmpty();

        assertThat(capture.status()).isEqualTo(204);
        assertThat(capture.body()).isNull();
    }

    @Test
    @DisplayName("nothing written: status 200, no body, no headers")
    void nothingWrittenIsOkWithNoBody() {
        ResponseCapture capture = new ResponseCapture();

        assertThat(capture.status()).isEqualTo(200);
        assertThat(capture.body()).isNull();
        assertThat(capture.headers()).isEmpty();
    }

    @Test
    @DisplayName(
            "a streamed download is refused with UnsupportedOperationException and records nothing")
    void aDownloadIsRefusedAndRecordsNothing() {
        ResponseCapture capture = new ResponseCapture();
        DownloadFile file =
                DownloadFile.of(
                        "f.bin",
                        "application/octet-stream",
                        3,
                        new ByteArrayInputStream(new byte[] {1, 2, 3}));

        assertThatThrownBy(() -> capture.response().writeDownload(file))
                .isInstanceOf(UnsupportedOperationException.class);

        assertThat(capture.headers()).isEmpty();
        assertThat(capture.body()).isNull();
        assertThat(capture.status()).isEqualTo(200);
    }
}
