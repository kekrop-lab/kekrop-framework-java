package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;

/**
 * The happy-path oracle for the whole Jetty adapter: a real {@link KekropWeb} instance, on an
 * OS-assigned ephemeral port, serving the routes {@link EndToEndRouteRegistrar} registers via {@code
 * ServiceLoader} discovery (see the {@code META-INF/services} resource next to that fixture) — standing
 * in for a {@code kekrop-web-handler}-generated controller. Verifies route match
 * and dispatch, the automatic {@code HEAD}/{@code OPTIONS} routes and the {@code 404}/{@code 405}/
 * {@code 500} paths {@link RequestDispatchHandler} itself owns, and that no Jetty type or leaked
 * exception detail ever reaches the wire.
 *
 * <p>Pins {@code WEB-CORE-DISPATCH-1}, {@code WEB-CORE-DISPATCH-2}, {@code WEB-CORE-DISPATCH-3}.
 *
 * <p>Pins {@code WEB-CORE-DISPATCH-4}, {@code WEB-CORE-REQUEST-8}, {@code WEB-CORE-MULTIPART-10}.
 */
class KekropWebEndToEndTest {

    private KekropWeb web;
    private HttpClient client;

    @BeforeEach
    void startServer() {
        KekropWebConfig config = KekropWebConfig.builder().port(0).build();
        web = KekropWeb.start(config);
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull URI uri(@NotNull String pathAndQuery) {
        return URI.create("http://localhost:" + web.port() + pathAndQuery);
    }

    @Test
    void getOnARegisteredRouteInvokesTheHandlerAndWritesJson() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH)).build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValue("application/json; charset=UTF-8");
        assertThat(response.body()).isEqualTo("{\"message\":\"hello, world\"}");
    }

    @Test
    void queryParameterReachesTheHandler() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(
                                        uri(EndToEndRouteRegistrar.GREETING_PATH + "?name=Ann"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.body()).isEqualTo("{\"message\":\"hello, Ann\"}");
    }

    @Test
    void anUnregisteredPathIsA404WithAProblemBody() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri("/no-such-route")).build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValue("application/problem+json; charset=UTF-8");
        assertThat(response.body()).contains("\"status\":404");
    }

    @Test
    void aRegisteredPathWithTheWrongVerbIsA405CarryingAllow() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                                .POST(HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(405);
        List<String> allow = response.headers().allValues("Allow");
        assertThat(allow).hasSize(1);
        assertThat(allow.getFirst()).contains("GET").contains("HEAD");
    }

    @Test
    void optionsIsAnsweredDirectlyFromTheRouteTable() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.headers().firstValue("Allow"))
                .hasValueSatisfying(value -> assertThat(value).contains("GET").contains("HEAD"));
        assertThat(response.body()).isEmpty();
    }

    @Test
    void headIsServedAutomaticallyFromGetWithNoBody() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEmpty();
    }

    @Test
    void anEscapedExceptionMapsToAGeneric500LeakingNothing() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.FAILING_PATH)).build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.body())
                .doesNotContain("deliberate test failure")
                .doesNotContain("IllegalStateException");
        assertThat(response.body()).contains("An unexpected error occurred.");
    }

    @Test
    void
            aSerializationFailureAfterContentTypeWasAlreadyChosenStillProducesExactlyOneContentTypeHeader()
                    throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.UNSERIALIZABLE_PATH))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(500);
        List<String> contentTypeValues = response.headers().allValues("Content-Type");
        assertThat(contentTypeValues).hasSize(1);
        assertThat(contentTypeValues.getFirst())
                .isEqualTo("application/problem+json; charset=UTF-8");
        assertThat(response.body()).contains("An unexpected error occurred.");
    }

    @Test
    void aMalformedPercentEncodedQueryStringAnswers400MalformedRequest() throws Exception {
        // Pins WEB-CORE-DISPATCH-13.
        // java.net.URI (and therefore java.net.http.HttpClient) validates percent-encoding at
        // construction and refuses "%ZZ" outright - a genuinely malformed query string can only
        // reach
        // the wire via a raw socket, bypassing every client-side URI sanity check.
        RawHttpResponse response =
                sendRawRequest(
                        "GET "
                                + EndToEndRouteRegistrar.GREETING_PATH
                                + "?name=%ZZ&token=s3cretValue HTTP/1.1");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body())
                .contains("MALFORMED_REQUEST")
                .doesNotContain("An unexpected error occurred.");
        // The detail is fixed and echoes no client bytes (WEB-CORE-DISPATCH-13).
        assertThat(response.body())
                .contains("The query string is not validly percent-encoded.")
                .doesNotContain("%ZZ")
                .doesNotContain("s3cretValue")
                .doesNotContain("token=");
        assertThat(response.headerLines())
                .anyMatch(line -> line.startsWith("Content-Type: application/problem+json"));
    }

    @Test
    void getOnADownloadRouteStreamsTheFileWithItsOwnContentTypeAndDisposition() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.DOWNLOAD_PATH)).build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValue("text/plain; charset=UTF-8");
        assertThat(response.headers().firstValue("Content-Disposition"))
                .hasValue("attachment; filename=\"greeting.txt\"");
        assertThat(response.body()).isEqualTo("the downloaded file's own content");
    }

    @Test
    void headOnADownloadRouteReportsTheTrueLengthWithNoBody() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.DOWNLOAD_PATH))
                                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Length"))
                .hasValue(
                        String.valueOf(
                                "the downloaded file's own content"
                                        .getBytes(StandardCharsets.UTF_8)
                                        .length));
        assertThat(response.body()).isEmpty();
    }

    @Test
    void postingMultipartFormDataReachesTheHandlerAsFieldsAndAFile() throws Exception {
        String boundary = "KekropE2EBoundary";
        byte[] multipartBody =
                ("--"
                                + boundary
                                + "\r\n"
                                + "Content-Disposition: form-data; name=\"title\"\r\n\r\n"
                                + "my upload\r\n"
                                + "--"
                                + boundary
                                + "\r\n"
                                + "Content-Disposition: form-data; name=\"upload\"; filename=\"note.txt\"\r\n"
                                + "Content-Type: text/plain\r\n\r\n"
                                + "file body\r\n"
                                + "--"
                                + boundary
                                + "--\r\n")
                        .getBytes(StandardCharsets.UTF_8);

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.UPLOAD_PATH))
                                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                                .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        EndToEndRouteRegistrar.UploadSummary summary =
                KekropJson.readValue(response.body(), EndToEndRouteRegistrar.UploadSummary.class);
        assertThat(summary.title()).isEqualTo("my upload");
        assertThat(summary.fileName()).isEqualTo("note.txt");
        assertThat(summary.fileContent()).isEqualTo("file body");
    }

    @Test
    void postingAnUnsupportedContentTypeToTheUploadRouteIs415() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.UPLOAD_PATH))
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(415);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValue("application/problem+json; charset=UTF-8");
        assertThat(response.body()).contains("\"status\":415");
    }

    private record RawHttpResponse(
            int status, @NotNull List<String> headerLines, @NotNull String body) {}

    /**
     * Sends {@code requestLine} over a plain {@link Socket}, bypassing every client-side URI validation
     * {@link HttpClient} itself would apply — the only way to reach the server with wire bytes a real
     * client library would refuse to construct in the first place.
     */
    private @NotNull RawHttpResponse sendRawRequest(@NotNull String requestLine)
            throws IOException {
        try (Socket socket = new Socket("localhost", web.port())) {
            OutputStream out = socket.getOutputStream();
            out.write(
                    (requestLine + "\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String text =
                    new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int headerEnd = text.indexOf("\r\n\r\n");
            String[] headerLines = text.substring(0, headerEnd).split("\r\n");
            String body = text.substring(headerEnd + 4);
            int status = Integer.parseInt(headerLines[0].split(" ")[1]);
            return new RawHttpResponse(
                    status, Arrays.asList(headerLines).subList(1, headerLines.length), body);
        }
    }

    @Test
    void anUnrecognizedHttpMethodIsAnOrdinary404WithAProblemBody() throws Exception {
        RawHttpResponse response =
                sendRawRequest("BREW " + EndToEndRouteRegistrar.GREETING_PATH + " HTTP/1.1");

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.headerLines())
                .anyMatch(line ->
                        line.equalsIgnoreCase(
                                        "Content-Type: application/problem+json;charset=utf-8")
                                || line.equalsIgnoreCase(
                                        "Content-Type: application/problem+json; charset=UTF-8"));
        assertThat(response.body())
                .isEqualTo(
                        KekropJson.writeValueAsString(
                                org.kekrop.web.core.problem.ProblemDetails.notFound(
                                        "No route accepts the HTTP method 'BREW'.")));
    }

    @Test
    void anUnmatchedPathAnswersTheExactNotFoundProblem() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri("/no-such-route")).build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValue("application/problem+json; charset=UTF-8");
        assertThat(response.body())
                .isEqualTo(
                        KekropJson.writeValueAsString(
                                org.kekrop.web.core.problem.ProblemDetails.notFound(
                                        "No route matches '/no-such-route'.")));
    }

    @Test
    void aKnownPathWithAnUnregisteredVerbAnswersTheExact405ProblemAndTheSortedAllowHeader()
            throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.MULTI_VERB_PATH))
                                .method("PATCH", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(405);
        assertThat(response.headers().allValues("Allow"))
                .containsExactly("DELETE, GET, HEAD, POST, PUT");
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValue("application/problem+json; charset=UTF-8");
        assertThat(response.body())
                .isEqualTo(
                        KekropJson.writeValueAsString(
                                org.kekrop.web.core.problem.ProblemDetails.methodNotAllowed(
                                        "The 'PATCH' method is not allowed for this path.")));
    }

    @Test
    void optionsOnAKnownPathIsA204WithTheSortedAllowHeaderAndNoBody() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.MULTI_VERB_PATH))
                                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.headers().allValues("Allow"))
                .containsExactly("DELETE, GET, HEAD, POST, PUT");
        assertThat(response.body()).isEmpty();
    }

    private void restartServer() {
        web.close();
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
    }

    @Test
    void anEscapedExceptionIsLoggedInFullThroughWarnAndAnsweredWithTheGeneric500()
            throws Exception {
        CapturingLog log = new CapturingLog();
        restartServer();

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.FAILING_PATH)).build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.body())
                .isEqualTo(
                        KekropJson.writeValueAsString(
                                org.kekrop.web.core.problem.ProblemDetails.internalServerError()));
        assertThat(log.warnings).hasSize(1);
        assertThat(log.warnings.getFirst())
                .startsWith(
                        "Unhandled IllegalStateException dispatching GET "
                                + EndToEndRouteRegistrar.FAILING_PATH
                                + ":\n")
                .contains("deliberate test failure")
                .contains("at org.kekrop.web.core.server.EndToEndRouteRegistrar");
    }

    @Test
    void aResponseAlreadyWrittenBeforeTheFailureIsNeverReplacedButTheFailureIsStillLogged()
            throws Exception {
        CapturingLog log = new CapturingLog();
        restartServer();

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.WRITE_THEN_THROW_PATH))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"message\":\"already written\"}");
        Await.until(() -> !log.warnings.isEmpty(), 5_000);
        assertThat(log.warnings).hasSize(1);
        assertThat(log.warnings.getFirst())
                .startsWith(
                        "Unhandled IllegalStateException dispatching GET "
                                + EndToEndRouteRegistrar.WRITE_THEN_THROW_PATH
                                + ":");
    }

    @Test
    void aHeadServedFromGetRunsTheHandlerUnchangedSendsTheTrueLengthAndClosesTheDownloadUnread()
            throws Exception {
        int callsBefore = EndToEndRouteRegistrar.TRACKED_HANDLER_CALLS.get();
        long readBefore = EndToEndRouteRegistrar.TRACKED_BYTES_READ.get();
        int closesBefore = EndToEndRouteRegistrar.TRACKED_CLOSES.get();

        HttpResponse<String> head =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.TRACKED_DOWNLOAD_PATH))
                                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(head.statusCode()).isEqualTo(200);
        assertThat(head.body()).isEmpty();
        assertThat(head.headers().firstValue("Content-Length"))
                .hasValue(String.valueOf("tracked content".length()));
        assertThat(head.headers().firstValue("Content-Disposition"))
                .hasValue("attachment; filename=\"tracked.txt\"");
        assertThat(EndToEndRouteRegistrar.TRACKED_HANDLER_CALLS.get()).isEqualTo(callsBefore + 1);
        assertThat(EndToEndRouteRegistrar.TRACKED_BYTES_READ.get()).isEqualTo(readBefore);
        assertThat(EndToEndRouteRegistrar.TRACKED_CLOSES.get()).isEqualTo(closesBefore + 1);

        HttpResponse<String> get =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.TRACKED_DOWNLOAD_PATH))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(get.body()).isEqualTo("tracked content");
        assertThat(get.headers().firstValue("Content-Length"))
                .hasValue(String.valueOf("tracked content".length()));
        assertThat(EndToEndRouteRegistrar.TRACKED_BYTES_READ.get())
                .isEqualTo(readBefore + "tracked content".length());
    }

    @Test
    void aDownloadOfUnknownLengthStreamsChunkedAndIsNeverPulledIntoMemoryWhole() throws Exception {
        long pulledBefore = EndToEndRouteRegistrar.BIG_DOWNLOAD_BYTES_PULLED.get();

        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(10_000);
            socket.getOutputStream()
                    .write(
                            ("GET "
                                            + EndToEndRouteRegistrar.BIG_DOWNLOAD_PATH
                                            + " HTTP/1.1\r\nHost: localhost\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            byte[] firstChunk = socket.getInputStream().readNBytes(1 << 20);
            String head =
                    new String(
                                    firstChunk,
                                    0,
                                    Math.min(firstChunk.length, 600),
                                    StandardCharsets.ISO_8859_1)
                            .toLowerCase();

            assertThat(firstChunk).hasSize(1 << 20);
            assertThat(head)
                    .contains("transfer-encoding: chunked")
                    .doesNotContain("content-length");
            // The source holds 512 MiB: a copy that buffered it whole would have pulled all of it
            // by now.
            long pulled = EndToEndRouteRegistrar.BIG_DOWNLOAD_BYTES_PULLED.get() - pulledBefore;
            assertThat(pulled).isGreaterThan(0L).isLessThan(128L * 1024 * 1024);
            socket.setSoLinger(true, 0);
        }
    }
}
