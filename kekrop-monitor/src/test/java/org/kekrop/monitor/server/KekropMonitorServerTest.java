package org.kekrop.monitor.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.lifecycle.RunningModulesForTests;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.monitor.KekropMonitorException;
import org.kekrop.monitor.config.KekropMonitorConfig;

/**
 * Oracle for {@link KekropMonitorServer} driven directly over real HTTP on an ephemeral port, with an
 * exact fake module set handed in through {@link RunningModulesForTests} (no {@code KekropLifecycle}
 * run needed). Complements {@code KekropMonitorEndToEndTest}, which drives the same server through the
 * real module and lifecycle.
 */
class KekropMonitorServerTest {

    private static final @NotNull HttpClient HTTP_CLIENT = HttpClient.newHttpClient();

    private static final @NotNull List<String> KNOWN_PATHS =
            List.of(
                    KekropMonitorServer.PATH_LIVE,
                    KekropMonitorServer.PATH_READY,
                    KekropMonitorServer.PATH_METRICS);

    /** A fake module with a fixed id and a caller-controlled {@code ready()}. */
    private record FakeModule(@NotNull String id, @NotNull BooleanSupplier readiness)
            implements KekropModule {

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {}

        @Override
        public boolean ready() {
            return readiness.getAsBoolean();
        }
    }

    private static @NotNull KekropModule ready(@NotNull String id) {
        return new FakeModule(id, () -> true);
    }

    private static @NotNull KekropMonitorServer open(
            int timeoutSeconds, @NotNull KekropModule... modules) {
        return KekropMonitorServer.open(
                new KekropMonitorConfig(true, 0, timeoutSeconds),
                RunningModulesForTests.of(List.of(modules)));
    }

    private static @NotNull HttpResponse<String> send(
            int port, @NotNull String method, @NotNull String path) throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .method(method, HttpRequest.BodyPublishers.noBody())
                        .build();
        return HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }

    // Pins: MONITOR-HEALTH-5
    @Test
    void noRunningModuleAnswers200WithAnEmptyChecksObject() throws Exception {
        KekropMonitorServer server = open(2);
        try {
            HttpResponse<String> response = send(server.port(), "GET", "/health/ready");

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo("{\"status\":\"UP\",\"checks\":{}}");
        } finally {
            server.stop();
        }
    }

    // Pins: MONITOR-HEALTH-5
    @Test
    void checksEntriesKeepTheRunningModulesOrder() throws Exception {
        KekropMonitorServer server = open(2, ready("zeta"), ready("alpha"), ready("mid"));
        try {
            HttpResponse<String> response = send(server.port(), "GET", "/health/ready");

            assertThat(response.body())
                    .isEqualTo(
                            "{\"status\":\"UP\",\"checks\":{\"zeta\":\"UP\",\"alpha\":\"UP\",\"mid\":\"UP\"}}");
        } finally {
            server.stop();
        }
    }

    // Pins: MONITOR-HEALTH-6
    @Test
    void healthBodiesAreUtf8JsonAndAModuleIdIsEscaped() throws Exception {
        KekropMonitorServer server = open(2, ready("q\"b\\s\u0001\né"));
        try {
            HttpResponse<String> live = send(server.port(), "GET", "/health/live");
            HttpResponse<String> readyAnswer = send(server.port(), "GET", "/health/ready");

            assertThat(live.headers().firstValue("Content-Type"))
                    .hasValue("application/json; charset=utf-8");
            assertThat(readyAnswer.headers().firstValue("Content-Type"))
                    .hasValue("application/json; charset=utf-8");
            assertThat(readyAnswer.body())
                    .isEqualTo(
                            "{\"status\":\"UP\",\"checks\":{\"q\\\"b\\\\s\\u0001\\né\":\"UP\"}}");
        } finally {
            server.stop();
        }
    }

    // Pins: MONITOR-ROUTING-3
    @Test
    void everyMethodOtherThanGetAnswers405WithNoBodyAndNoContentType() throws Exception {
        KekropMonitorServer server = open(2);
        try {
            for (String path : KNOWN_PATHS) {
                for (String method : List.of("HEAD", "PUT", "DELETE", "POST")) {
                    HttpResponse<String> response = send(server.port(), method, path);

                    assertThat(response.statusCode()).as(method + " " + path).isEqualTo(405);
                    assertThat(response.body()).as(method + " " + path).isEmpty();
                    assertThat(response.headers().firstValue("Content-Type"))
                            .as(method + " " + path)
                            .isEmpty();
                }
            }
        } finally {
            server.stop();
        }
    }

    // Pins: MONITOR-ROUTING-3
    @Test
    void theMethodIsComparedIgnoringCaseAndTheQueryStringNeverChangesTheMatch() throws Exception {
        KekropMonitorServer server = open(2);
        try {
            assertThat(send(server.port(), "GET", "/health/live?x=1").statusCode()).isEqualTo(200);
            assertThat(send(server.port(), "get", "/health/live").statusCode()).isEqualTo(200);
        } finally {
            server.stop();
        }
    }

    // Pins: MONITOR-ROUTING-3
    @Test
    void anUnknownPathAnswers404WithNoBodyAndNoContentType() throws Exception {
        KekropMonitorServer server = open(2);
        try {
            HttpResponse<String> response = send(server.port(), "GET", "/nope");

            assertThat(response.statusCode()).isEqualTo(404);
            assertThat(response.body()).isEmpty();
            assertThat(response.headers().firstValue("Content-Type")).isEmpty();
        } finally {
            server.stop();
        }
    }

    // Pins: MONITOR-READINESS-6
    @Test
    void anErrorThrownFromReadyCountsAsDown() throws Exception {
        KekropModule failing =
                new FakeModule(
                        "failing",
                        () -> {
                            throw new AssertionError("an Error, not an Exception");
                        });
        KekropMonitorServer server = open(2, failing);
        try {
            HttpResponse<String> response = send(server.port(), "GET", "/health/ready");

            assertThat(response.statusCode()).isEqualTo(503);
            assertThat(response.body()).contains("\"failing\":\"DOWN\"");
        } finally {
            server.stop();
        }
    }

    // Pins: MONITOR-READINESS-7
    @Test
    void twoHangingModulesDelayOneProbeByAtLeastTwiceTheTimeout() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        BooleanSupplier hang =
                () -> {
                    try {
                        return release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                };
        KekropMonitorServer server =
                open(1, new FakeModule("h1", hang), new FakeModule("h2", hang));
        try {
            long started = System.nanoTime();
            HttpResponse<String> response = send(server.port(), "GET", "/health/ready");
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

            assertThat(response.statusCode()).isEqualTo(503);
            assertThat(response.body()).contains("\"h1\":\"DOWN\"", "\"h2\":\"DOWN\"");
            assertThat(elapsedMillis).isGreaterThanOrEqualTo(1_900L);
        } finally {
            release.countDown();
            server.stop();
        }
    }

    // Pins: MONITOR-METRICS-2
    @Test
    void aCounterIncrementedBetweenTwoMetricsRequestsShowsItsNewValueInTheSecond()
            throws Exception {
        KekropMonitorServer server = open(2);
        try {
            String uniqueName = "kekrop.monitor.test.fresh." + System.nanoTime();
            String prometheusName = uniqueName.replace('.', '_') + "_total";
            var counter = KekropMetrics.counter(uniqueName);
            counter.increment();

            HttpResponse<String> first = send(server.port(), "GET", "/metrics");
            counter.increment();
            HttpResponse<String> second = send(server.port(), "GET", "/metrics");

            assertThat(first.body()).contains(prometheusName + " 1.0");
            assertThat(second.body()).contains(prometheusName + " 2.0");
        } finally {
            server.stop();
        }
    }

    // Pins: MONITOR-SERVER-4
    @Test
    void openingAnOccupiedPortThrowsNamingThePortWithTheIoExceptionAsCause() throws Exception {
        try (ServerSocket occupier = new ServerSocket(0)) {
            int port = occupier.getLocalPort();

            assertThatThrownBy(() ->
                            KekropMonitorServer.open(
                                    new KekropMonitorConfig(true, port, 2),
                                    RunningModulesForTests.of(List.of())))
                    .isInstanceOf(KekropMonitorException.class)
                    .hasMessage("Failed to open the kekrop-monitor service port " + port + ".")
                    .hasCauseInstanceOf(IOException.class);
        }
    }

    // Pins: MONITOR-SERVER-4
    @Test
    void openIgnoresTheEnabledFlagAndPortResolvesARequestedZero() throws Exception {
        KekropMonitorServer server =
                KekropMonitorServer.open(
                        new KekropMonitorConfig(false, 0, 2), RunningModulesForTests.of(List.of()));
        try {
            assertThat(server.port()).isPositive();
            assertThat(send(server.port(), "GET", "/health/live").statusCode()).isEqualTo(200);
        } finally {
            server.stop();
        }
    }

    // Pins: MONITOR-SERVER-5
    @Test
    void afterStopTheFormerlyBoundPortRefusesConnections() throws Exception {
        KekropMonitorServer server = open(2);
        int port = server.port();
        new Socket(InetAddress.getLoopbackAddress(), port).close();

        server.stop();

        assertThatThrownBy(() -> new Socket(InetAddress.getLoopbackAddress(), port).close())
                .isInstanceOf(IOException.class);
    }
}
