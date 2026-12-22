package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;

/**
 * The wire-level oracle for the non-multipart request-body size cap: a declared
 * {@code Content-Length} over the limit is refused with {@code 413}/{@code CONTENT_TOO_LARGE}; a chunked
 * body (no declared length) is cut at the limit the same way; a body at exactly the limit is accepted; a
 * per-route override ({@link EndToEndRouteRegistrar#ECHO_BODY_LIMITED_PATH}) wins over the server's own
 * configured default in both directions. Exercised through {@code EndToEndRouteRegistrar.echoBody} over
 * a real, started {@link KekropWeb} instance — never against {@link RequestDispatchHandler} directly.
 *
 * <p>Pins {@code WEB-CORE-BODY-1}, {@code WEB-CORE-BODY-2}, {@code WEB-CORE-DISPATCH-9}.
 */
class BodySizeLimitEndToEndTest {

    private static final long TINY_CAP_BYTES = 10;

    private KekropWeb web;
    private HttpClient client;

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    @Test
    void aBodyAtExactlyTheGlobalLimitIsAccepted() throws Exception {
        startServerWithMaxBodySize(TINY_CAP_BYTES);

        HttpResponse<String> response =
                postBytes(EndToEndRouteRegistrar.ECHO_BODY_PATH, new byte[(int) TINY_CAP_BYTES]);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(echoedLength(response)).isEqualTo((int) TINY_CAP_BYTES);
    }

    @Test
    void aDeclaredContentLengthOverTheGlobalLimitIsRefusedAs413() throws Exception {
        startServerWithMaxBodySize(TINY_CAP_BYTES);

        HttpResponse<String> response =
                postBytes(
                        EndToEndRouteRegistrar.ECHO_BODY_PATH, new byte[(int) TINY_CAP_BYTES + 1]);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValue("application/problem+json; charset=UTF-8");
        assertThat(response.body())
                .contains("\"status\":413")
                .contains("\"code\":\"CONTENT_TOO_LARGE\"");
    }

    @Test
    void aChunkedBodyOverTheGlobalLimitIsCutAndRefusedAs413() throws Exception {
        startServerWithMaxBodySize(TINY_CAP_BYTES);
        byte[] oversized = new byte[(int) TINY_CAP_BYTES + 1];
        Arrays.fill(oversized, (byte) 'x');

        // ofInputStream(Supplier) carries no known content length - java.net.http sends it chunked
        // (Transfer-Encoding: chunked, no Content-Length), exercising the "cut while reading" path
        // BodySizeLimitInputStream owns, never the declared-length refusal buildRequest owns.
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.ECHO_BODY_PATH))
                                .POST(
                                        HttpRequest.BodyPublishers.ofInputStream(
                                                () -> new java.io.ByteArrayInputStream(oversized)))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("\"code\":\"CONTENT_TOO_LARGE\"");
    }

    @Test
    void aPerRouteLimitWidensBeyondATinyGlobalDefault() throws Exception {
        startServerWithMaxBodySize(TINY_CAP_BYTES);
        byte[] body = new byte[(int) EndToEndRouteRegistrar.ECHO_BODY_LIMITED_MAX_BYTES];

        // Bigger than the server's own tiny global cap, but exactly at the per-route override - the
        // override must win, never the server's own default.
        HttpResponse<String> response =
                postBytes(EndToEndRouteRegistrar.ECHO_BODY_LIMITED_PATH, body);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(echoedLength(response)).isEqualTo(body.length);
    }

    @Test
    void aPerRouteLimitNarrowsBelowAGenerousGlobalDefault() throws Exception {
        // The server's own global cap is the framework default (1 MiB) - far larger than the
        // per-route
        // override below, which must still win.
        web = KekropWeb.start(defaultConfig());
        client = HttpClient.newHttpClient();
        byte[] tooLargeForTheRoute =
                new byte[(int) EndToEndRouteRegistrar.ECHO_BODY_LIMITED_MAX_BYTES + 1];

        HttpResponse<String> response =
                postBytes(EndToEndRouteRegistrar.ECHO_BODY_LIMITED_PATH, tooLargeForTheRoute);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("\"code\":\"CONTENT_TOO_LARGE\"");
    }

    private @NotNull HttpResponse<String> postBytes(@NotNull String path, byte @NotNull [] body)
            throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(path))
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private int echoedLength(@NotNull HttpResponse<String> response) {
        return KekropJson.readValue(response.body(), EndToEndRouteRegistrar.EchoBodyResult.class)
                .length();
    }

    private @NotNull URI uri(@NotNull String path) {
        return URI.create("http://localhost:" + web.port() + path);
    }

    private void startServerWithMaxBodySize(long maxBodySizeBytes) {
        web = KekropWeb.start(configWithMaxBodySize(maxBodySizeBytes));
        client = HttpClient.newHttpClient();
    }

    private static @NotNull KekropWebConfig configWithMaxBodySize(long maxBodySizeBytes) {
        return KekropWebConfig.builder().port(0).maxBodySizeBytes(maxBodySizeBytes).build();
    }

    private static @NotNull KekropWebConfig defaultConfig() {
        return configWithMaxBodySize(KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES);
    }

    @Test
    void aDeclaredContentLengthOverTheLimitIsRefusedBeforeASingleBodyByteIsRead() throws Exception {
        startServerWithMaxBodySize(TINY_CAP_BYTES);

        try (java.net.Socket socket = new java.net.Socket("localhost", web.port())) {
            socket.setSoTimeout(3000);
            socket.getOutputStream()
                    .write(
                            ("POST "
                                            + EndToEndRouteRegistrar.ECHO_BODY_PATH
                                            + " HTTP/1.1\r\n"
                                            + "Host: localhost\r\nContent-Length: 11\r\nConnection: close\r\n\r\n")
                                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();

            // Not one body byte is ever sent: a server that waited for the body would hang until
            // the
            // socket timeout instead of answering the status line at once.
            String statusLine =
                    new java.io.BufferedReader(
                                    new java.io.InputStreamReader(
                                            socket.getInputStream(),
                                            java.nio.charset.StandardCharsets.US_ASCII))
                            .readLine();

            assertThat(statusLine).startsWith("HTTP/1.1 413");
        }
    }

    @Test
    void aMultipartBodyPassesThroughUnchangedAndTheCapNeverAppliesToIt() throws Exception {
        startServerWithMaxBodySize(TINY_CAP_BYTES);
        String boundary = "CapBoundary";
        byte[] multipart =
                ("--"
                                + boundary
                                + "\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\n"
                                + "a title that is far longer than the ten byte cap\r\n--"
                                + boundary
                                + "--\r\n")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(multipart.length).isGreaterThan((int) TINY_CAP_BYTES);

        for (String mediaType : new String[] {"multipart/form-data", "Multipart/Form-Data"}) {
            HttpResponse<String> response =
                    client.send(
                            HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.UPLOAD_PATH))
                                    .header("Content-Type", mediaType + "; boundary=" + boundary)
                                    .POST(HttpRequest.BodyPublishers.ofByteArray(multipart))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).as(mediaType).isEqualTo(200);
        }
    }

    @Test
    void aBodyCapViolationAnswers413WithTheExceptionsMessageAndCodeAndIsLoggedAsAWarning()
            throws Exception {
        CapturingLog log = new CapturingLog();
        web = KekropWeb.start(configWithMaxBodySize(TINY_CAP_BYTES));
        client = HttpClient.newHttpClient();

        HttpResponse<String> response =
                postBytes(
                        EndToEndRouteRegistrar.ECHO_BODY_PATH, new byte[(int) TINY_CAP_BYTES + 1]);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body())
                .isEqualTo(
                        KekropJson.writeValueAsString(
                                org.kekrop.web.core.problem.ProblemDetails.of(
                                        413,
                                        "Payload Too Large",
                                        "Request declares Content-Length 11 bytes, which exceeds the configured maximum request body "
                                                + "size of 10 bytes.",
                                        "CONTENT_TOO_LARGE")));
        assertThat(log.warnings)
                .anyMatch(line ->
                        line.contains("POST " + EndToEndRouteRegistrar.ECHO_BODY_PATH)
                                && line.contains(
                                        "exceeds the configured maximum request body size of 10 bytes"));
    }
}
