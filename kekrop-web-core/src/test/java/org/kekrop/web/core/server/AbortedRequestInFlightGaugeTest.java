package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * Pins {@code WEB-CORE-METRICS-4} for a request that {@link KekropWeb#stop()} aborts while its handler is
 * running ({@code WEB-CORE-SERVER-11}): every request counted into {@code http.server.requests.active} is
 * counted out again, whether the aborted handler then returns normally or throws.
 *
 * <p>The gauge is JVM-wide ({@code WEB-CORE-METRICS-9}), so every test reads its pre-request value itself and
 * compares against it, never against {@code 0}. A failing run must not poison the other test classes of the
 * JVM: the handler latches are released in {@code finally}. That is all the cleanup does: if the fix regresses,
 * the JVM-wide gauge stays off after this class and tests of other classes that assert absolute gauge values may
 * fail for a misleading reason; this class's own tests fail loudly first.
 */
@DisplayName(
        "An aborted request is counted out of http.server.requests.active (WEB-CORE-METRICS-4)")
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class AbortedRequestInFlightGaugeTest {

    private static final Pattern GAUGE =
            Pattern.compile("^http_server_requests_active (\\S+)$", Pattern.MULTILINE);

    private KekropWeb web;

    @AfterEach
    void cleanUp() {
        AbortedHandlerRouteRegistrar.disarm();
        if (web != null) {
            web.stop();
        }
    }

    @Test
    @DisplayName(
            "the handler returns normally after the abort: the gauge reads its pre-request value")
    void gaugeReturnsToPreRequestValueWhenTheAbortedHandlerReturnsNormally() throws Exception {
        assertGaugeRestoredAfterAbort(AbortedHandlerRouteRegistrar.RETURNING_PATH);
    }

    @Test
    @DisplayName("the handler throws after the abort: the gauge reads its pre-request value")
    void gaugeReturnsToPreRequestValueWhenTheAbortedHandlerThrows() throws Exception {
        assertGaugeRestoredAfterAbort(AbortedHandlerRouteRegistrar.THROWING_PATH);
    }

    @Test
    @DisplayName(
            "the handler has returned and its response write is pending when stop() aborts it: the gauge reads its pre-request value")
    void gaugeReturnsToPreRequestValueWhenTheResponseWriteIsPendingAtStop() throws Exception {
        AbortedHandlerRouteRegistrar.reset();
        web = KekropWeb.start(config());
        double before = gauge();
        double after;
        // A raw socket that sends the request and never reads the response: the 64 MiB body cannot
        // fit the
        // socket buffers, so the write stays pending after the handler has returned.
        try (Socket client = new Socket(InetAddress.getLoopbackAddress(), web.port())) {
            try {
                client.getOutputStream()
                        .write(
                                ("GET "
                                                + AbortedHandlerRouteRegistrar.PENDING_WRITE_PATH
                                                + " HTTP/1.1\r\nHost: localhost\r\n\r\n")
                                        .getBytes(StandardCharsets.US_ASCII));
                client.getOutputStream().flush();
                assertThat(
                                AbortedHandlerRouteRegistrar.WRITE_STARTED
                                        .get()
                                        .await(10, TimeUnit.SECONDS))
                        .as("the handler must have started its response write")
                        .isTrue();
                // The handler has returned and the write is held pending by the unread socket.
                assertThat(awaitGaugeAtLeast(before + 1.0, 2_000))
                        .as("the request whose write is pending is still counted in")
                        .isEqualTo(before + 1.0);

                web.stop();

                after = awaitGaugeAtMost(before, 2_000);
            } finally {
                AbortedHandlerRouteRegistrar.disarm();
            }
        }

        assertThat(after)
                .as(
                        "http.server.requests.active after stop() returned (pre-request value %s)",
                        before)
                .isEqualTo(before);
    }

    private void assertGaugeRestoredAfterAbort(@NotNull String path) throws Exception {
        AbortedHandlerRouteRegistrar.reset();
        web = KekropWeb.start(config());
        double before = gauge();
        double after;
        // The client is a try-with-resources resource, but HttpClient.close() waits without a bound
        // for every
        // request still in flight, so a connection the stopped server leaves unanswered would hang
        // the build in
        // the implicit close(). The inner finally therefore calls shutdownNow(), which returns at
        // once, before
        // close() runs; close() then finds nothing left to wait for. The request timeout bounds the
        // request itself.
        try (HttpClient client = HttpClient.newHttpClient()) {
            try {
                client.sendAsync(
                        HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + path))
                                .timeout(Duration.ofSeconds(30))
                                .build(),
                        HttpResponse.BodyHandlers.discarding());
                try {
                    assertThat(
                                    AbortedHandlerRouteRegistrar.ENTERED
                                            .get()
                                            .await(10, TimeUnit.SECONDS))
                            .as("the handler must have been entered before the server is stopped")
                            .isTrue();
                    assertThat(awaitGaugeAtLeast(before + 1.0, 2_000))
                            .as("the blocked request is counted in")
                            .isEqualTo(before + 1.0);

                    web.stop();

                    after = awaitGaugeAtMost(before, 2_000);
                } finally {
                    AbortedHandlerRouteRegistrar.disarm();
                }
            } finally {
                client.shutdownNow();
            }
        }

        assertThat(after)
                .as(
                        "http.server.requests.active after stop() returned (pre-request value %s)",
                        before)
                .isEqualTo(before);
    }

    /** Reads the gauge, polling briefly until it is at most {@code expected}; returns the last reading. */
    @SuppressWarnings("BusyWait")
    private static double awaitGaugeAtMost(double expected, long timeoutMillis)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMillis * 1_000_000L;
        double value = gauge();
        while (value > expected && System.nanoTime() < deadline) {
            Thread.sleep(10);
            value = gauge();
        }
        return value;
    }

    /** Reads the gauge, polling briefly until it is at least {@code expected}; returns the last reading. */
    @SuppressWarnings("BusyWait")
    private static double awaitGaugeAtLeast(double expected, long timeoutMillis)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMillis * 1_000_000L;
        double value = gauge();
        while (value < expected && System.nanoTime() < deadline) {
            Thread.sleep(10);
            value = gauge();
        }
        return value;
    }

    private static double gauge() {
        Matcher matcher = GAUGE.matcher(KekropMetrics.scrape());
        return matcher.find() ? Double.parseDouble(matcher.group(1)) : 0.0;
    }

    private static @NotNull KekropWebConfig config() {
        return KekropWebConfig.builder().port(0).build();
    }
}
