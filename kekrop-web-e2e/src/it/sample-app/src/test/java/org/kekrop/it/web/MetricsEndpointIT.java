package org.kekrop.it.web;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.it.prometheus.PrometheusExposition;
import org.kekrop.it.prometheus.PrometheusSample;
import org.kekrop.it.prometheus.PrometheusTextFormatParser;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.monitor.KekropMonitorModule;
import org.kekrop.monitor.config.KekropMonitorConfig;
import org.kekrop.web.core.config.KekropWebConfig;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * the end-to-end oracle: unlike every other {@code *IT} in this
 * sandbox, the app under test here is started through {@link KekropLifecycle#start(ClassLoader,
 * KekropModuleRegistry)} — never {@link org.kekrop.web.core.server.KekropWeb#start(KekropWebConfig)}
 * directly — because {@code kekrop-monitor} (and its {@code GET /metrics} endpoint) is itself a
 * {@code kekrop-lifecycle} module and never comes up on the direct path. {@code monitor.port=0}
 * (ephemeral, read back via {@link KekropMonitorModule#boundPort()}); {@code kekrop-web}'s own port is
 * picked with a real free-port lookup (the same accepted "find a free port before the module opens it"
 * race {@code kekrop-database-e2e}'s own {@code HealthProbe#freePort()} already uses — see that class's
 * Javadoc) rather than the literal {@code 0}, since unlike {@link KekropMonitorModule}, {@code
 * org.kekrop.web.core.KekropWebModule} exposes no public accessor for the port it actually bound.
 *
 * <p>Proves, over one real {@code GET /metrics} scrape each time: (1) three requests to {@code
 * /items/1}, {@code /items/2}, {@code /items/3} record under the ONE route-template series {@code
 * route="/items/{id}"}, never three per-id series; (2) an unknown path records {@code
 * route="UNMATCHED"}, status class {@code 4xx}, and a route whose handler lets an unmapped exception
 * escape ({@link MetricsProbeController#boom()}) records status class {@code 5xx}; (3) opening and
 * closing a {@link GameSocket} connection moves {@code ws_connections_active} up and back down, and
 * {@code ws_messages_in_total}/{@code ws_messages_out_total} count the exact frames exchanged; (4) the
 * Jetty thread-pool gauges {@link org.kekrop.web.core.server.KekropWeb} registers are present; (5) the
 * whole body parses as valid Prometheus text exposition format 0.0.4 via {@link
 * PrometheusTextFormatParser} (the parser, copied verbatim into this sandbox's own test
 * sources — see that class's own Javadoc "Reusable by design" note).
 *
 * <p>Every count below is asserted as a DELTA across one {@code GET /metrics} scrape taken immediately
 * before and immediately after the action under test, never as an absolute value: {@code
 * kekrop-metrics}' registry is a single JVM-wide anchor (the same "single global anchor" caveat {@link
 * org.kekrop.web.core.server.KekropWeb}'s own Javadoc records for its Jetty gauges), and this sandbox's
 * {@code maven-failsafe-plugin} execution runs every {@code *IT} class in this module in ONE shared
 * fork (no {@code forkCount}/{@code reuseForks} override here — see
 * WEB-E2E-TESTING-2) — other suites (e.g. {@code RouteTableEdgesIT}'s own {@code /items/7} and {@code
 * /no-such-route} calls, {@code GameSocketIT}'s own socket traffic) share the identical counters.
 */
class MetricsEndpointIT {

    private static final @NotNull HttpClient HTTP_CLIENT = HttpClient.newHttpClient();
    private static final @NotNull String METRIC_HTTP_REQUESTS = "http_server_requests_seconds_count";
    private static final @NotNull String METRIC_WS_CONNECTIONS = "ws_connections_active";
    private static final @NotNull String METRIC_WS_MESSAGES_IN = "ws_messages_in_total";
    private static final @NotNull String METRIC_WS_MESSAGES_OUT = "ws_messages_out_total";

    // Pins WEB-E2E-SAMPLE-17, WEB-E2E-SAMPLE-28.
    @Test
    void metricsEndpointRecordsRouteTemplatesStatusClassesSocketsAndJettyGaugesAsParsablePrometheusText()
            throws Exception {
        int webPort = freePort();
        KekropWebConfig webConfig = KekropWebConfig.builder().port(webPort).build();
        KekropMonitorConfig monitorConfig =
                new KekropMonitorConfig(true, 0, KekropMonitorConfig.DEFAULT_CHECK_TIMEOUT_SECONDS);
        KekropModuleRegistry registry = KekropModuleRegistry.builder()
                .put(KekropWebConfig.class, webConfig)
                .put(KekropMonitorConfig.class, monitorConfig)
                .build();

        KekropLifecycleHandle handle = KekropLifecycle.start(getClass().getClassLoader(), registry);
        try {
            int monitorPort = boundMonitorPort(handle);

            // Scope point 5: the very first scrape already proves the content type and grammar.
            HttpResponse<String> firstScrape = httpGet(monitorPort, "/metrics");
            assertThat(firstScrape.statusCode()).isEqualTo(200);
            assertThat(firstScrape.headers().firstValue("Content-Type")).hasValue(KekropMetrics.contentType());
            PrometheusExposition before = PrometheusTextFormatParser.parse(firstScrape.body());

            // Scope point 1: three different ids, all under the one path template.
            for (int id = 1; id <= 3; id++) {
                HttpResponse<String> response = httpGet(webPort, "/items/" + id);
                assertThat(response.statusCode()).isEqualTo(200);
            }

            // Scope point 2: an unknown path (UNMATCHED, 4xx) and an unmapped exception (5xx).
            HttpResponse<String> unknown = httpGet(webPort, "/no-such-metrics-route");
            assertThat(unknown.statusCode()).isEqualTo(404);
            HttpResponse<String> boom = httpGet(webPort, "/metrics-probe/boom");
            assertThat(boom.statusCode()).isEqualTo(500);

            PrometheusExposition afterHttp = scrape(monitorPort);

            assertThat(countDelta(before, afterHttp, "GET", "/items/{id}", "2xx"))
                    .as("the three /items/{id} requests must collapse into ONE series, counted exactly")
                    .isEqualTo(3.0);
            assertThat(countDelta(before, afterHttp, "GET", "UNMATCHED", "4xx"))
                    .as("the unknown path must record under route=UNMATCHED, status class 4xx")
                    .isEqualTo(1.0);
            assertThat(countDelta(before, afterHttp, "GET", "/metrics-probe/boom", "5xx"))
                    .as("a route whose handler lets an unmapped exception escape must record status class 5xx")
                    .isEqualTo(1.0);
            assertThat(afterHttp.samplesNamed(METRIC_HTTP_REQUESTS))
                    .as("never a per-id series -- only the route TEMPLATE is ever a tag value")
                    .noneSatisfy(sample -> assertThat(sample.label("route"))
                            .isIn("/items/1", "/items/2", "/items/3"));

            // Scope point 4: the Jetty thread-pool gauges KekropWeb registers are present.
            assertThat(afterHttp.families().keySet())
                    .as("Jetty thread-pool gauges present in the scrape")
                    .contains("jetty_threads_size", "jetty_threads_busy", "jetty_threads_idle",
                            "jetty_threads_queue", "jetty_connections_active");

            // Scope point 3: a socket connection moves ws_connections_active up, then back down, and
            // ws_messages_in/out count the exact frames this test exchanges.
            PrometheusExposition beforeSocket = afterHttp;
            double connectionsBefore = gaugeValue(beforeSocket, METRIC_WS_CONNECTIONS);
            double messagesInBefore = gaugeValue(beforeSocket, METRIC_WS_MESSAGES_IN);
            double messagesOutBefore = gaugeValue(beforeSocket, METRIC_WS_MESSAGES_OUT);

            RecordingListener listener = new RecordingListener();
            WebSocket socket = HTTP_CLIENT.newWebSocketBuilder()
                    .header("Authorization", "Bearer metrics-it-511")
                    .buildAsync(URI.create("ws://localhost:" + webPort + "/game/511"), listener)
                    .get(5, TimeUnit.SECONDS);
            try {
                listener.nextMessage(); // welcome
                listener.nextMessage(); // joined

                PrometheusExposition duringConnection = scrape(monitorPort);
                assertThat(gaugeValue(duringConnection, METRIC_WS_CONNECTIONS))
                        .as("the connections gauge must move UP by exactly one open connection")
                        .isEqualTo(connectionsBefore + 1.0);

                socket.sendText("{\"type\":\"whoami\"}", true).get(5, TimeUnit.SECONDS);
                listener.nextMessage(); // whoami reply
            } finally {
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "metrics-it done").get(5, TimeUnit.SECONDS);
            }

            PrometheusExposition afterSocket =
                    pollUntilGaugeEquals(monitorPort, METRIC_WS_CONNECTIONS, connectionsBefore, Duration.ofSeconds(5));
            assertThat(gaugeValue(afterSocket, METRIC_WS_CONNECTIONS))
                    .as("the connections gauge must move back DOWN once the connection is closed")
                    .isEqualTo(connectionsBefore);
            // One text frame sent by this test (the "whoami" message).
            assertThat(gaugeValue(afterSocket, METRIC_WS_MESSAGES_IN)).isEqualTo(messagesInBefore + 1.0);
            // Three frames sent BY the server: welcome + joined (both on @OnOpen) + the whoami reply.
            assertThat(gaugeValue(afterSocket, METRIC_WS_MESSAGES_OUT)).isEqualTo(messagesOutBefore + 3.0);
        } finally {
            handle.shutdown();
        }
    }

    /**
     * Finds a currently-free TCP port for {@code kekrop-web}'s own configured port BEFORE the lifecycle
     * opens it — the same accepted "find a free port" race {@code kekrop-database-e2e}'s own {@code
     * HealthProbe#freePort()} already uses (see this class's own Javadoc for why: unlike {@code
     * kekrop-monitor}, {@code KekropWebModule} exposes no public accessor to read the bound port back
     * afterward).
     */
    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    /**
     * Finds {@link KekropMonitorModule} in {@code handle}'s own startup order and reads back the port it
     * actually bound (mirrors {@code kekrop-database-e2e}'s own {@code HealthProbe#boundMonitorPort}).
     */
    private static int boundMonitorPort(@NotNull KekropLifecycleHandle handle) {
        return handle.startupOrder().stream()
                .filter(KekropMonitorModule.class::isInstance)
                .map(KekropMonitorModule.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "KekropMonitorModule was not found in the lifecycle's own startup order."))
                .boundPort()
                .orElseThrow(() -> new AssertionError(
                        "KekropMonitorModule.boundPort() was empty -- monitor.enabled must be true here."));
    }

    private static @NotNull HttpResponse<String> httpGet(int port, @NotNull String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static @NotNull PrometheusExposition scrape(int monitorPort) throws Exception {
        HttpResponse<String> response = httpGet(monitorPort, "/metrics");
        assertThat(response.statusCode()).isEqualTo(200);
        return PrometheusTextFormatParser.parse(response.body());
    }

    private static double gaugeValue(@NotNull PrometheusExposition exposition, @NotNull String name) {
        return exposition.sample(name, Map.of()).map(PrometheusSample::value).orElse(0.0);
    }

    private static double countDelta(@NotNull PrometheusExposition before, @NotNull PrometheusExposition after,
                                      @NotNull String method, @NotNull String route, @NotNull String statusClass) {
        Map<String, String> tags = Map.of("method", method, "route", route, "status", statusClass);
        double beforeValue = before.sample(METRIC_HTTP_REQUESTS, tags).map(PrometheusSample::value).orElse(0.0);
        double afterValue = after.sample(METRIC_HTTP_REQUESTS, tags)
                .map(PrometheusSample::value)
                .orElseThrow(() -> new AssertionError(
                        METRIC_HTTP_REQUESTS + tags + " not present in the scrape taken after the request(s)."));
        return afterValue - beforeValue;
    }

    /**
     * Polls {@code GET /metrics} on {@code monitorPort} until the named gauge equals {@code expected} or
     * {@code timeout} elapses, returning the last scrape either way — the same "poll, never silently
     * swallow a timeout" discipline {@code kekrop-database-e2e}'s own {@code
     * HealthProbe#pollUntilStatus} already uses: a still-wrong value at the deadline surfaces through
     * this test's own assertion against the returned (possibly still-wrong) exposition.
     */
    private static @NotNull PrometheusExposition pollUntilGaugeEquals(int monitorPort, @NotNull String name,
                                                                        double expected, @NotNull Duration timeout)
            throws Exception {
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        PrometheusExposition exposition = scrape(monitorPort);
        while (gaugeValue(exposition, name) != expected && System.nanoTime() < deadlineNanos) {
            Thread.sleep(50);
            exposition = scrape(monitorPort);
        }
        return exposition;
    }

    /**
     * Collects every complete text message a connection receives, in order (the identical pattern
     * {@code GameSocketIT}'s own {@code RecordingListener} already establishes in this sandbox).
     */
    private static final class RecordingListener implements WebSocket.Listener {

        private final @NotNull BlockingQueue<String> messages = new LinkedBlockingQueue<>();

        @Override
        public @NotNull CompletionStage<?> onText(@NotNull WebSocket webSocket, @NotNull CharSequence data, boolean last) {
            if (last) {
                messages.add(data.toString());
            }
            webSocket.request(1);
            return null;
        }

        @NotNull String nextMessage() throws InterruptedException {
            String message = messages.poll(5, TimeUnit.SECONDS);
            if (message == null) {
                throw new AssertionError("No socket message received within 5 seconds.");
            }
            return message;
        }
    }
}
