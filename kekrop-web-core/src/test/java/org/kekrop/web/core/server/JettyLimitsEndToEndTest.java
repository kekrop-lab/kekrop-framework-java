package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * The wire-level oracle for the configurable Jetty limits OTHER than the
 * request-body cap ({@link BodySizeLimitEndToEndTest} owns that one): a request-header block over {@link
 * KekropWebConfig#maxHeaderSizeBytes()} gets Jetty's OWN {@code 431} response (no {@code ProblemDetails}
 * body, no {@code code} — recorded as out of scope); and a server started with every
 * other Jetty limit set to a distinctive, non-default value ({@link KekropWebConfig#minThreads()}/{@link
 * KekropWebConfig#maxThreads()}/{@link KekropWebConfig#idleTimeoutSeconds()}/{@link
 * KekropWebConfig#maxConnections()}) still starts and serves an ordinary request correctly — proving
 * those four values are threaded through {@code KekropWeb#prepare} without breaking startup or ordinary
 * dispatch, the one property directly and reliably observable for a thread-pool size or a timeout over a
 * real, but short-lived, test run.
 *
 * <p>Pins {@code WEB-CORE-SERVER-8}, {@code WEB-CORE-SERVER-9}.
 */
class JettyLimitsEndToEndTest {

    private KekropWeb web;
    private HttpClient client;

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    @Test
    void aRequestHeaderBlockOverTheConfiguredLimitGetsJettysOwn431() throws Exception {
        web = KekropWeb.start(configWithMaxHeaderSizeBytes(200));
        client = HttpClient.newHttpClient();
        String oversizedHeaderValue = "x".repeat(4000);

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                                .header("X-Oversized", oversizedHeaderValue)
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(431);
        // No framework ProblemDetails body for this one - out of scope by design:
        // Jetty answers before this framework's own routing ever runs.
        assertThat(response.headers().firstValue("Content-Type"))
                .map(String::toLowerCase)
                .satisfiesAnyOf(
                        value -> assertThat(value).isEmpty(),
                        value ->
                                assertThat(value.orElseThrow())
                                        .doesNotContain("application/problem+json"));
    }

    @Test
    void nonDefaultThreadPoolIdleTimeoutAndConnectionLimitStillServeAnOrdinaryRequest()
            throws Exception {
        KekropWebConfig config =
                KekropWebConfig.builder()
                        .port(0)
                        .minThreads(4)
                        .maxThreads(40)
                        .idleTimeoutSeconds(90)
                        .maxConnections(50)
                        .build();
        web = KekropWeb.start(config);
        client = HttpClient.newHttpClient();

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH)).build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
    }

    private @NotNull URI uri(@NotNull String path) {
        return URI.create("http://localhost:" + web.port() + path);
    }

    private static @NotNull KekropWebConfig configWithMaxHeaderSizeBytes(int maxHeaderSizeBytes) {
        return KekropWebConfig.builder().port(0).maxHeaderSizeBytes(maxHeaderSizeBytes).build();
    }

    private static @NotNull KekropWebConfig configWithLimits(
            int minThreads,
            int maxThreads,
            int idleTimeoutSeconds,
            int maxHeaderSizeBytes,
            int maxConnections) {
        return KekropWebConfig.builder()
                .port(0)
                .minThreads(minThreads)
                .maxThreads(maxThreads)
                .idleTimeoutSeconds(idleTimeoutSeconds)
                .maxHeaderSizeBytes(maxHeaderSizeBytes)
                .maxConnections(maxConnections)
                .build();
    }

    private static org.eclipse.jetty.server.Server jettyServerOf(KekropWeb target)
            throws Exception {
        java.lang.reflect.Field field = KekropWeb.class.getDeclaredField("server");
        field.setAccessible(true);
        return (org.eclipse.jetty.server.Server) field.get(target);
    }

    @Test
    void thePoolTheIdleTimeoutTheHeaderSizeAndTheConnectionLimitComeFromTheConfiguration()
            throws Exception {
        web = KekropWeb.prepare(configWithLimits(4, 40, 90, 12_345, 50));
        org.eclipse.jetty.server.Server server = jettyServerOf(web);
        org.eclipse.jetty.server.ServerConnector connector =
                (org.eclipse.jetty.server.ServerConnector) server.getConnectors()[0];
        org.eclipse.jetty.util.thread.QueuedThreadPool pool =
                (org.eclipse.jetty.util.thread.QueuedThreadPool) server.getThreadPool();

        assertThat(pool.getMaxThreads()).isEqualTo(40);
        assertThat(pool.getMinThreads()).isEqualTo(4);
        assertThat(connector.getIdleTimeout()).isEqualTo(90_000L);
        assertThat(
                        connector
                                .getConnectionFactory(
                                        org.eclipse.jetty.server.HttpConnectionFactory.class)
                                .getHttpConfiguration()
                                .getRequestHeaderSize())
                .isEqualTo(12_345);
        assertThat(server.getBeans(org.eclipse.jetty.server.NetworkConnectionLimit.class))
                .hasSize(1);
        assertThat(
                        server.getBeans(org.eclipse.jetty.server.NetworkConnectionLimit.class)
                                .iterator()
                                .next()
                                .getMaxNetworkConnectionCount())
                .isEqualTo(50);
    }

    @Test
    void aZeroConnectionLimitInstallsNoLimitAtAll() throws Exception {
        web = KekropWeb.prepare(configWithLimits(8, 200, 30, 8192, 0));

        assertThat(
                        jettyServerOf(web)
                                .getBeans(org.eclipse.jetty.server.NetworkConnectionLimit.class))
                .isEmpty();
    }

    @Test
    void theOversizedHeaderAnswerCarriesNoFrameworkProblemCode() throws Exception {
        web = KekropWeb.start(configWithMaxHeaderSizeBytes(200));
        client = HttpClient.newHttpClient();

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                                .header("X-Oversized", "x".repeat(4000))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(431);
        assertThat(response.body()).doesNotContain("\"code\"");
    }
}
