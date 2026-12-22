package org.kekrop.it.web;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real-HTTP oracle for the non-multipart request-body cap, its per-route
 * {@code @MaxBodySize} override, and the configurable Jetty request-header limit — the
 * contribution: every scenario below runs against a real
 * {@code kekrop-maven-plugin}-generated dispatcher and a real started {@link KekropWeb}, the one thing
 * {@code kekrop-web-core}'s own unit-level {@code BodySizeLimitEndToEndTest}/{@code
 * JettyLimitsEndToEndTest} (a hand-registered route, never generated codegen) cannot prove.
 *
 * <p>This sandbox builds no {@code kekrop.properties} bootstrap of its own — every scenario below
 * constructs its own {@link KekropWebConfig} directly (the same pattern every other {@code *IT} suite in
 * this module already uses, e.g. {@code FileUploadDownloadIT}), so "a raised {@code
 * web.max-body-size-bytes} takes effect" is proven by raising {@link KekropWebConfig#maxBodySizeBytes()}
 * at server construction rather than through the property file {@code KekropWebConfigLoader} reads in a
 * real application.
 *
 * <p><b>The connection-limit leg ({@link KekropWebConfig#maxConnections()}) is deliberately NOT
 * exercised here</b> — see WEB-E2E-SAMPLE-19 for why: proving
 * genuine refusal over real HTTP would need a timing race against Jetty's own acceptor, not a
 * deterministic assertion, and this module sits on the merge barrier
 * ({@code workflow.md} §5/§6), which must never carry a flaky check.
 */
class BodySizeAndHeaderLimitsIT {

    /** {@code {"data":""}}'s own fixed overhead in bytes — every byte in {@link #jsonBody} beyond this is one {@code x}. */
    private static final int ENVELOPE_BYTES = 11;

    /**
     * Bigger than the framework default (1 MiB) but smaller than {@link BodyCapController#WIDE_MAX_BODY_SIZE_BYTES}
     * (5 MiB) — a value the default would refuse and the raised server config accepts.
     */
    private static final long RAISED_MAX_BODY_SIZE_BYTES = 2L * 1024 * 1024;

    private static final int TINY_MAX_HEADER_SIZE_BYTES = 200;

    private KekropWeb web;
    private HttpClient client;

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    // Pins WEB-E2E-SAMPLE-18.
    @Test
    void aDeclaredContentLengthOverTheDefaultOneMebibyteLimitIs413AndNeverReachesTheRoute() throws Exception {
        start(defaultConfig());
        int invocationsBefore = BodyCapController.DEFAULT_ROUTE_INVOCATIONS.get();
        byte[] body = jsonBody((int) KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES + 1);

        HttpResponse<String> response = postBytes("/body-cap/narrow", body);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        assertThat(response.body()).contains("\"status\":413").contains("\"code\":\"CONTENT_TOO_LARGE\"");
        // The route method itself is never reached on this path - the client may stop sending, and the
        // handler must never have observed the body at all.
        assertThat(BodyCapController.DEFAULT_ROUTE_INVOCATIONS.get()).isEqualTo(invocationsBefore);
    }

    // Pins WEB-E2E-SAMPLE-18.
    @Test
    void aChunkedBodyOverTheDefaultLimitIs413OnceItCrossesTheLimit() throws Exception {
        start(defaultConfig());
        int invocationsBefore = BodyCapController.DEFAULT_ROUTE_INVOCATIONS.get();
        byte[] body = jsonBody((int) KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES + 1);

        // ofInputStream(Supplier) carries no known content length - java.net.http sends it chunked
        // (Transfer-Encoding: chunked, no Content-Length), exercising BodySizeLimitInputStream's own
        // "cut while reading" path, never buildRequest's declared-length refusal above.
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri("/body-cap/narrow"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("\"code\":\"CONTENT_TOO_LARGE\"");
        assertThat(BodyCapController.DEFAULT_ROUTE_INVOCATIONS.get()).isEqualTo(invocationsBefore);
    }

    // Pins WEB-E2E-SAMPLE-18.
    @Test
    void aBodyJustUnderTheDefaultLimitIsAccepted() throws Exception {
        start(defaultConfig());
        int invocationsBefore = BodyCapController.DEFAULT_ROUTE_INVOCATIONS.get();
        int size = (int) KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES - 1;
        byte[] body = jsonBody(size);

        HttpResponse<String> response = postBytes("/body-cap/narrow", body);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(readResult(response).length()).isEqualTo(size - ENVELOPE_BYTES);
        assertThat(BodyCapController.DEFAULT_ROUTE_INVOCATIONS.get()).isEqualTo(invocationsBefore + 1);
    }

    // Pins WEB-E2E-SAMPLE-29.
    @Test
    void aPerRouteMaxBodySizeAcceptsThreeMebibytesTheDefaultRejectsOnTheSiblingRoute() throws Exception {
        start(defaultConfig());
        byte[] threeMebibytes = jsonBody(3 * 1024 * 1024);
        assertThat(threeMebibytes.length).isLessThanOrEqualTo((int) BodyCapController.WIDE_MAX_BODY_SIZE_BYTES);

        HttpResponse<String> rejectedByTheDefault = postBytes("/body-cap/narrow", threeMebibytes);
        HttpResponse<String> acceptedByTheOverride = postBytes("/body-cap/wide", threeMebibytes);

        assertThat(rejectedByTheDefault.statusCode()).isEqualTo(413);
        assertThat(acceptedByTheOverride.statusCode()).isEqualTo(200);
        assertThat(readResult(acceptedByTheOverride).length()).isEqualTo(3 * 1024 * 1024 - ENVELOPE_BYTES);
    }

    // Pins WEB-E2E-SAMPLE-29.
    @Test
    void aRaisedGlobalMaxBodySizeBytesTakesEffect() throws Exception {
        start(config(RAISED_MAX_BODY_SIZE_BYTES, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES));
        // Bigger than the framework default (1 MiB), which would have refused this exact body - accepted
        // here only because this server's own configured max-body-size-bytes was raised past it.
        int size = (int) KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES + 1024;
        byte[] body = jsonBody(size);

        HttpResponse<String> response = postBytes("/body-cap/narrow", body);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(readResult(response).length()).isEqualTo(size - ENVELOPE_BYTES);
    }

    // Pins WEB-E2E-SAMPLE-20.
    @Test
    void aRequestHeaderOverTheConfiguredMaximumIs431() throws Exception {
        start(config(KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES, TINY_MAX_HEADER_SIZE_BYTES));
        String oversizedHeaderValue = "x".repeat(4000);

        // Jetty answers this itself, before routing ever runs (RequestDispatchHandler's own Javadoc) -
        // an ordinary, already-registered route (ItemController's) is enough, no body-cap route needed.
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri("/items/1")).header("X-Oversized", oversizedHeaderValue).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(431);
    }

    private void start(@NotNull KekropWebConfig config) {
        web = KekropWeb.start(config);
        client = HttpClient.newHttpClient();
    }

    private @NotNull URI uri(@NotNull String path) {
        return URI.create("http://localhost:" + web.port() + path);
    }

    /**
     * Posts with {@code Expect: 100-continue} over HTTP/1.1: the client withholds the body until the server
     * answers, so a refusal by declared Content-Length (413) is read as a complete response instead of racing
     * the upload - without it the server may close mid-upload and the client sees a reset
     * ({@code HTTP/1.1 header parser received no bytes}),.
     */
    private @NotNull HttpResponse<String> postBytes(@NotNull String path, byte @NotNull [] body) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path))
                        .version(HttpClient.Version.HTTP_1_1)
                        .expectContinue(true)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static @NotNull BodyCapResult readResult(@NotNull HttpResponse<String> response) {
        return KekropJson.readValue(response.body(), BodyCapResult.class);
    }

    /**
     * Builds a {@code {"data":"xxx...xxx"}} JSON body at EXACTLY {@code totalBytes} — the byte length a
     * scenario needs is what defines the boundary it is testing, so this must be precise, not
     * approximate.
     */
    private static byte @NotNull [] jsonBody(int totalBytes) {
        int dataChars = totalBytes - ENVELOPE_BYTES;
        StringBuilder json = new StringBuilder(totalBytes);
        json.append("{\"data\":\"");
        json.append("x".repeat(Math.max(0, dataChars)));
        json.append("\"}");
        return json.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private static @NotNull KekropWebConfig defaultConfig() {
        return config(KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES);
    }

    private static @NotNull KekropWebConfig config(long maxBodySizeBytes, int maxHeaderSizeBytes) {
        return KekropWebConfig.builder()
                .port(0)
                .maxBodySizeBytes(maxBodySizeBytes)
                .maxHeaderSizeBytes(maxHeaderSizeBytes)
                .build();
    }
}
