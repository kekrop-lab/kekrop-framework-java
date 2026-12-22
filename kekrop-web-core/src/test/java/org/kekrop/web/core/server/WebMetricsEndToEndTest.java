package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;

/**
 * The wire-level oracle for {@link RequestDispatchHandler}'s own HTTP metrics: a request to a
 * templated route records under the TEMPLATE, never the concrete path; an
 * unknown path records {@code UNMATCHED}; a thrown error records {@code 5xx}; an over-cap body increments
 * the {@code body-size} limit-rejection counter; in-flight returns to {@code 0} once a request completes.
 * Every assertion here reads {@link KekropMetrics#scrape()} — a JVM-wide, cumulative registry every other
 * test in this module also writes to — so every check is either a DELTA (rejection counter, in-flight) or
 * a bare substring PRESENCE check (timer tag combinations), never an exact absolute count, which would be
 * order-dependent across the whole test suite.
 *
 * <p>Pins {@code WEB-CORE-METRICS-2}, {@code WEB-CORE-METRICS-3}, {@code WEB-CORE-METRICS-4}, {@code WEB-CORE-METRICS-5}.
 *
 * <p>Pins {@code WEB-CORE-METRICS-10}: an unrecognized method token is tagged {@code _OTHER}, a known verb keeps its name, the access log keeps the raw token.
 *
 * <p>Pins {@code WEB-CORE-METRICS-7}: the registration of the five gauges at prepare time; their supplier is by design the first server prepared in the JVM (the fact's own first-supplier-wins limitation), so only presence and a finite reading are observable.
 */
class WebMetricsEndToEndTest {

    private KekropWeb web;
    private HttpClient client;

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(defaultConfig());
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
    void aRequestToATemplatedRouteRecordsUnderTheTemplateNeverTheConcretePath() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri("/greet/ann")).build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);

        String scrape = KekropMetrics.scrape();

        assertThat(scrape).contains("http_server_requests_seconds_count");
        assertThat(scrape).contains("method=\"GET\"");
        assertThat(scrape)
                .contains("route=\"" + EndToEndRouteRegistrar.GREETING_BY_NAME_PATH + "\"");
        assertThat(scrape).contains("status=\"2xx\"");
        assertThat(scrape).doesNotContain("route=\"/greet/ann\"");
    }

    @Test
    void anUnknownPathRecordsUnmatched() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri("/no-such-route-508")).build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(404);

        String scrape = KekropMetrics.scrape();

        assertThat(scrape).contains("route=\"UNMATCHED\"");
        assertThat(scrape).contains("status=\"4xx\"");
    }

    @Test
    void aThrownErrorRecordsAFivexxStatus() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.FAILING_PATH)).build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(500);

        String scrape = KekropMetrics.scrape();

        assertThat(scrape).contains("route=\"" + EndToEndRouteRegistrar.FAILING_PATH + "\"");
        assertThat(scrape).contains("status=\"5xx\"");
    }

    @Test
    void inFlightReturnsToZeroOnceARequestCompletes() throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH)).build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);

        assertThat(awaitGaugeValue("http_server_requests_active", 0.0, 2_000)).isTrue();
    }

    /**
     * Presence-only coverage for {@link KekropWeb}'s own Jetty thread-pool/connection gauges —
     * never an exact value, per {@link KekropWeb}'s own Javadoc: a restart
     * within the same JVM (every other test in this module also starts/stops a {@link KekropWeb}) leaves
     * these five gauges reading whichever instance registered first, by {@code KekropMetrics#gauge}'s own
     * documented contract, so only NAME presence is a stable thing to assert here.
     */
    @Test
    void jettyThreadPoolAndConnectionGaugeNamesArePresent() {
        String scrape = KekropMetrics.scrape();

        assertThat(scrape).contains("jetty_threads_size");
        assertThat(scrape).contains("jetty_threads_busy");
        assertThat(scrape).contains("jetty_threads_idle");
        assertThat(scrape).contains("jetty_threads_queue");
        assertThat(scrape).contains("jetty_connections_active");
    }

    @Test
    void anOverCapBodyIncrementsTheBodySizeRejectionCounter() throws Exception {
        String metricLine = "http_server_requests_rejected_total{reason=\"body-size\"}";
        double before = currentValue(KekropMetrics.scrape(), metricLine);

        byte[] tooLarge = new byte[(int) EndToEndRouteRegistrar.ECHO_BODY_LIMITED_MAX_BYTES + 1];
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.ECHO_BODY_LIMITED_PATH))
                                .POST(HttpRequest.BodyPublishers.ofByteArray(tooLarge))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(413);

        double after = currentValue(KekropMetrics.scrape(), metricLine);
        assertThat(after).isEqualTo(before + 1.0);
    }

    /**
     * Polls {@link KekropMetrics#scrape()} for {@code metricName}'s own untagged value equal to
     * {@code expected}, up to {@code timeoutMillis} — the gauge decrement ({@code
     * RequestDispatchHandler.AccessLoggingCallback.recordMetrics()}) happens on the same callback that
     * completes the client's own blocking {@code send()} call, so this should already hold by the time
     * this method is first called; the short poll only guards against the narrow scheduling window
     * between the client observing the last response byte and the server-side callback actually running.
     */
    @SuppressWarnings("BusyWait")
    private static boolean awaitGaugeValue(
            @NotNull String metricName, double expected, long timeoutMillis)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMillis * 1_000_000L;
        while (true) {
            if (currentValue(KekropMetrics.scrape(), metricName) == expected) {
                return true;
            }
            if (System.nanoTime() > deadline) {
                return false;
            }
            Thread.sleep(10);
        }
    }

    /**
     * Parses the numeric value Prometheus text exposition records right after {@code metricLinePrefix}
     * (the metric name, plus its {@code {tag="value",...}} block when present) — {@code 0.0} when the
     * line is not present at all yet (a counter/gauge nothing has touched). Anchored to the START of a
     * LINE ({@code ^}/{@code $}, {@link Pattern#MULTILINE}) so this only ever matches a genuine sample
     * line, never a {@code # HELP}/{@code # TYPE} comment line that happens to carry the same metric
     * name as a substring — a real risk a plain, unanchored search would hit.
     */
    private static double currentValue(
            @NotNull String scrapeText, @NotNull String metricLinePrefix) {
        Pattern pattern =
                Pattern.compile(
                        "^" + Pattern.quote(metricLinePrefix) + " (\\S+)$", Pattern.MULTILINE);
        Matcher matcher = pattern.matcher(scrapeText);
        if (!matcher.find()) {
            return 0.0;
        }
        return Double.parseDouble(matcher.group(1));
    }

    private static @NotNull KekropWebConfig defaultConfig() {
        return KekropWebConfig.builder().port(0).build();
    }

    private static @NotNull KekropWebConfig configWith(
            boolean accessLogEnabled,
            KekropWebConfig.AccessLogLevel level,
            long perFileUpload,
            long perRequestUpload,
            boolean secureCookiesRelaxed) {
        return KekropWebConfig.builder()
                .port(0)
                .maxUploadSizePerFileBytes(perFileUpload)
                .maxUploadSizePerRequestBytes(perRequestUpload)
                .secureCookiesRelaxed(secureCookiesRelaxed)
                .accessLogEnabled(accessLogEnabled)
                .accessLogLevel(level)
                .build();
    }

    private static double sample(@NotNull String metric, @NotNull String... labels) {
        double sum = 0.0;
        for (String line : KekropMetrics.scrape().split("\n")) {
            if (!line.startsWith(metric + "{")) {
                continue;
            }
            boolean all = true;
            for (String label : labels) {
                all &= line.contains(label);
            }
            if (all) {
                sum += Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1).trim());
            }
        }
        return sum;
    }

    private static void awaitSample(
            double expected, @NotNull String metric, @NotNull String... labels)
            throws InterruptedException {
        Await.until(() -> sample(metric, labels) == expected, 3_000);
        assertThat(sample(metric, labels))
                .as("%s %s", metric, java.util.Arrays.toString(labels))
                .isEqualTo(expected);
    }

    private void rawRequest(@NotNull String requestLine) throws Exception {
        try (java.net.Socket socket = new java.net.Socket("localhost", web.port())) {
            socket.getOutputStream()
                    .write(
                            (requestLine + "\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                                    .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            socket.getInputStream().readAllBytes();
        }
    }

    private static final String COUNT = "http_server_requests_seconds_count";

    @Test
    void everyRequestIsTimedExactlyOnceWithTheStatusClassWhateverTheAccessLogSwitch()
            throws Exception {
        String[] get = {"method=\"GET\"", "route=\"/greet/{name}\"", "status=\"2xx\""};
        double before = sample(COUNT, get);

        client.send(
                HttpRequest.newBuilder(uri("/greet/ann")).build(),
                HttpResponse.BodyHandlers.ofString());
        awaitSample(before + 1.0, COUNT, get);

        String[] head = {"method=\"HEAD\"", "route=\"/greet/{name}\"", "status=\"2xx\""};
        double headBefore = sample(COUNT, head);
        client.send(
                HttpRequest.newBuilder(uri("/greet/ann"))
                        .method("HEAD", HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        awaitSample(headBefore + 1.0, COUNT, head);

        assertThat(KekropMetrics.scrape())
                .doesNotContain("status=\"200\"")
                .doesNotContain("status=\"404\"");

        try (KekropWeb quiet =
                KekropWeb.start(
                        configWith(
                                false,
                                KekropWebConfig.DEFAULT_ACCESS_LOG_LEVEL,
                                KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES,
                                KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES,
                                false))) {
            double quietBefore = sample(COUNT, get);
            client.send(
                    HttpRequest.newBuilder(
                                    URI.create("http://localhost:" + quiet.port() + "/greet/bob"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            awaitSample(quietBefore + 1.0, COUNT, get);
        }
    }

    @Test
    void unknownMethodTokensCollapseIntoOneOtherSeriesAndNeverBecomeATagValue() throws Exception {
        String[] other = {"method=\"_OTHER\"", "route=\"UNMATCHED\"", "status=\"4xx\""};
        double before = sample(COUNT, other);

        rawRequest("FOO1 /greet HTTP/1.1");
        rawRequest("FOO2 /greet HTTP/1.1");

        awaitSample(before + 2.0, COUNT, other);
        String scrape = KekropMetrics.scrape();
        assertThat(
                        scrape.lines()
                                .filter(line -> line.startsWith(COUNT + "{"))
                                .filter(line ->
                                        line.contains("method=\"_OTHER\"")
                                                && line.contains("route=\"UNMATCHED\"")
                                                && line.contains("status=\"4xx\""))
                                .count())
                .as("one _OTHER series covers every unknown token")
                .isEqualTo(1L);
        assertThat(scrape).doesNotContain("FOO1").doesNotContain("FOO2");
    }

    @Test
    void aKnownVerbStillRecordsItsOwnNameAsTheMethodTag() throws Exception {
        String[] get = {"method=\"GET\"", "route=\"/greet/{name}\"", "status=\"2xx\""};
        double before = sample(COUNT, get);

        client.send(
                HttpRequest.newBuilder(uri("/greet/ann")).build(),
                HttpResponse.BodyHandlers.ofString());

        awaitSample(before + 1.0, COUNT, get);
    }

    @Test
    void theAccessLogKeepsTheRawMethodTokenWhileTheMetricTagIsBounded() throws Exception {
        java.util.List<String> infos = new CapturingLog().infos;
        try (KekropWeb logged = KekropWeb.start(defaultConfig())) {
            try (java.net.Socket socket = new java.net.Socket("localhost", logged.port())) {
                socket.getOutputStream()
                        .write(
                                "FOO1 /greet HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
                                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
                socket.getInputStream().readAllBytes();
            }
            Await.until(
                    () -> infos.stream().anyMatch(line -> line.startsWith("FOO1 /greet -> 404")),
                    3_000);
        }
        assertThat(infos).anyMatch(line -> line.startsWith("FOO1 /greet -> 404"));
    }

    @Test
    void everyAnswerThatReachedNoHandlerIsTaggedUnmatched() throws Exception {
        String[] notAllowed = {"method=\"POST\"", "route=\"UNMATCHED\"", "status=\"4xx\""};
        double notAllowedBefore = sample(COUNT, notAllowed);
        client.send(
                HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        awaitSample(notAllowedBefore + 1.0, COUNT, notAllowed);

        String[] options = {"method=\"OPTIONS\"", "route=\"UNMATCHED\"", "status=\"2xx\""};
        double optionsBefore = sample(COUNT, options);
        client.send(
                HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                        .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        awaitSample(optionsBefore + 1.0, COUNT, options);

        client.send(
                HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                        .header("Origin", "https://nobody.example")
                        .header("Access-Control-Request-Method", "GET")
                        .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        awaitSample(optionsBefore + 2.0, COUNT, options);
    }

    @Test
    void theInFlightGaugeAlreadyCountsTheRequestWhileItsHandlerRunsAndReturnsToZeroAfterwards()
            throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.INFLIGHT_PROBE_PATH))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(
                        KekropJson.readValue(
                                        response.body(),
                                        EndToEndRouteRegistrar.InFlightProbeResult.class)
                                .inFlight())
                .isGreaterThanOrEqualTo(1.0);
        assertThat(awaitGaugeValue("http_server_requests_active", 0.0, 2_000)).isTrue();
    }

    @Test
    void anUploadOverTheLimitIsCountedAsUploadSizeAndTimedAs4xx() throws Exception {
        String rejected = "http_server_requests_rejected_total{reason=\"upload-size\"}";
        String[] timer = {
            "method=\"POST\"",
            "route=\"" + EndToEndRouteRegistrar.UPLOAD_ESCAPING_PATH + "\"",
            "status=\"4xx\""
        };
        double counterBefore = currentValue(KekropMetrics.scrape(), rejected);
        double timerBefore = sample(COUNT, timer);
        String boundary = "MetricsBoundary";
        byte[] multipart =
                ("--"
                                + boundary
                                + "\r\n"
                                + "Content-Disposition: form-data; name=\"upload\"; filename=\"big.bin\"\r\n"
                                + "Content-Type: application/octet-stream\r\n\r\n"
                                + "0123456789\r\n--"
                                + boundary
                                + "--\r\n")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);

        try (KekropWeb tiny =
                KekropWeb.start(
                        configWith(
                                true,
                                KekropWebConfig.DEFAULT_ACCESS_LOG_LEVEL,
                                5,
                                50_000,
                                false))) {
            HttpResponse<String> response =
                    client.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://localhost:"
                                                            + tiny.port()
                                                            + EndToEndRouteRegistrar
                                                                    .UPLOAD_ESCAPING_PATH))
                                    .header(
                                            "Content-Type",
                                            "multipart/form-data; boundary=" + boundary)
                                    .POST(HttpRequest.BodyPublishers.ofByteArray(multipart))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).isEqualTo(413);
        }

        assertThat(currentValue(KekropMetrics.scrape(), rejected)).isEqualTo(counterBefore + 1.0);
        awaitSample(timerBefore + 1.0, COUNT, timer);
    }

    @Test
    void anOverCapBodyIsAlsoTimedAs4xxInAdditionToTheRejectionCounter() throws Exception {
        String[] timer = {
            "method=\"POST\"",
            "route=\"" + EndToEndRouteRegistrar.ECHO_BODY_LIMITED_PATH + "\"",
            "status=\"4xx\""
        };
        double before = sample(COUNT, timer);

        client.send(
                HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.ECHO_BODY_LIMITED_PATH))
                        .POST(
                                HttpRequest.BodyPublishers.ofByteArray(
                                        new byte
                                                [(int)
                                                                EndToEndRouteRegistrar
                                                                        .ECHO_BODY_LIMITED_MAX_BYTES
                                                        + 1]))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        awaitSample(before + 1.0, COUNT, timer);
    }

    @Test
    void preparingAServerRegistersTheFiveJettyGauges() {
        try (KekropWeb prepared = KekropWeb.prepare(defaultConfig())) {
            assertThat(prepared).isNotNull();
            String scrape = KekropMetrics.scrape();

            for (String name :
                    new String[] {
                        "jetty_threads_size",
                        "jetty_threads_busy",
                        "jetty_threads_idle",
                        "jetty_threads_queue",
                        "jetty_connections_active"
                    }) {
                assertThat(Double.isFinite(currentValue(scrape, name))).as(name).isTrue();
                assertThat(scrape).contains("\n" + name + " ");
            }
        }
    }
}
