package org.kekrop.monitor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.lifecycle.KekropRunningModules;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.monitor.config.KekropMonitorConfig;

/**
 * The end-to-end oracle: a real {@link com.sun.net.httpserver.HttpServer} on an ephemeral port
 * ({@code monitor.port=0}, the bound port read back through {@link KekropMonitorModule#boundPort()}),
 * exercised over real HTTP against fake {@link KekropModule} peers.
 * <p>
 * <b>Getting a real {@link KekropRunningModules} without a real {@code KekropMonitorModule} in the
 * mix.</b> {@link KekropRunningModules} has no public constructor and no public factory — the only way
 * to obtain a live instance is through a genuine {@link KekropLifecycle#start} run, which hands it to
 * every participating module's own {@code init}. Every scenario below except
 * {@link #liveRespondsWhileAnotherModulesInitIsStillRunning} therefore runs a {@link KekropLifecycle}
 * with a {@link CapturingModule} (plus whatever fake peers the scenario needs) to obtain that live view,
 * then constructs and drives {@link KekropMonitorModule} <b>directly</b> — never via {@code
 * ServiceLoader} — so the test controls the exact port and fake-module set without depending on
 * {@code kekrop-monitor}'s own {@code META-INF/services} registration.
 * <p>
 * {@link #liveRespondsWhileAnotherModulesInitIsStillRunning} is the one scenario that needs the REAL
 * {@link KekropMonitorModule#first()} ordering guarantee exercised for real, so it registers the actual
 * class via a synthetic {@code ServiceLoader} provider file instead.
 */
class KekropMonitorEndToEndTest {

    private static final @NotNull HttpClient HTTP_CLIENT = HttpClient.newHttpClient();
    private static final @NotNull String SERVICE_RESOURCE_NAME =
            "META-INF/services/" + KekropModule.class.getName();

    // ---- Fake KekropModule peers, discovered via a synthetic ServiceLoader provider file
    // -----------

    /** Captures the live {@link KekropRunningModules} view handed to every module's own {@code init}. */
    public static final class CapturingModule implements KekropModule {
        // No initializer by design: this is a test-only capture slot, genuinely unset until init()
        // below
        // runs as part of a KekropLifecycle test run — every read site in this class runs strictly
        // after
        // that, so it is never actually read as null, but nothing proves that to the compiler.
        @SuppressWarnings("NotNullFieldNotInitialized")
        static volatile @NotNull KekropRunningModules captured;

        public CapturingModule() {
            // ServiceLoader requires an accessible public no-arg constructor.
        }

        @NotNull
        @Override
        public String id() {
            return "capturing";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            captured = registry.get(KekropRunningModules.class, id());
        }
    }

    /** A toggleable fake peer, id {@code "b"} — starts not-ready. */
    public static final class ModuleB implements KekropModule {
        static final @NotNull AtomicBoolean READY = new AtomicBoolean(false);

        public ModuleB() {}

        @NotNull
        @Override
        public String id() {
            return "b";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {}

        @Override
        public boolean ready() {
            return READY.get();
        }
    }

    /** A second toggleable fake peer, id {@code "c"} — starts not-ready. */
    public static final class ModuleC implements KekropModule {
        static final @NotNull AtomicBoolean READY = new AtomicBoolean(false);

        public ModuleC() {}

        @NotNull
        @Override
        public String id() {
            return "c";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {}

        @Override
        public boolean ready() {
            return READY.get();
        }
    }

    /** A fake peer whose {@code ready()} blocks until released, counting how many times it was called. */
    public static final class HangingModule implements KekropModule {
        static final @NotNull AtomicInteger CALL_COUNT = new AtomicInteger();
        static volatile @NotNull CountDownLatch release = new CountDownLatch(1);

        public HangingModule() {}

        @NotNull
        @Override
        public String id() {
            return "hanging";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {}

        @Override
        @SuppressWarnings(
                "ResultOfMethodCallIgnored") // the 10s wait is only a safety net against an
        // actually-hanging test run; whether it timed out or was genuinely released, this always
        // returns
        // true either way — the test's own assertions are what actually verify the release happened
        public boolean ready() {
            CALL_COUNT.incrementAndGet();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return true;
        }
    }

    /** A fake peer whose {@code ready()} always throws. */
    public static final class ThrowingModule implements KekropModule {
        public ThrowingModule() {}

        @NotNull
        @Override
        public String id() {
            return "throwing";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {}

        @Override
        public boolean ready() {
            throw new IllegalStateException("boom: this module is never ready");
        }
    }

    /** Blocks in {@code init()} until released — for the run-first/live-during-startup scenario. */
    public static final class GateModule implements KekropModule {
        static volatile @NotNull CountDownLatch initEntered = new CountDownLatch(1);
        static volatile @NotNull CountDownLatch release = new CountDownLatch(1);

        public GateModule() {}

        @NotNull
        @Override
        public String id() {
            return "gate";
        }

        @Override
        @SuppressWarnings(
                "ResultOfMethodCallIgnored") // the 10s wait is only a safety net against an
        // actually-hanging test run; init() has nothing to return either way, so a timed-out vs.
        // genuinely-released wait are handled identically here — the test's own assertions verify
        // which
        // one actually happened
        public void init(@NotNull KekropModuleRegistry registry) {
            initEntered.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ---- Harness --------------------------------------------------------------------------------

    /**
     * Registers exactly {@code providers} as the {@code ServiceLoader}-discoverable {@link KekropModule}
     * set for one {@link KekropLifecycle#start} run — never the real classpath registration, so a
     * scenario controls precisely which fakes (and whether the real {@link KekropMonitorModule})
     * participate. Class loading itself still delegates to the parent, so both the fake classes above
     * and {@link KekropMonitorModule} resolve normally (mirrors {@code KekropModuleLoaderTest}'s own
     * {@code SingleServiceClassLoader} technique in {@code kekrop-lifecycle}).
     */
    private static @NotNull ClassLoader classLoaderRegistering(
            @NotNull Path tempDir, @NotNull List<Class<? extends KekropModule>> providers)
            throws IOException {
        Path serviceFile = tempDir.resolve("service-registration-" + System.nanoTime());
        Files.write(serviceFile, providers.stream().map(Class::getName).toList());
        URL serviceUrl = serviceFile.toUri().toURL();
        ClassLoader parent = KekropMonitorEndToEndTest.class.getClassLoader();
        return new ClassLoader(parent) {
            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                if (SERVICE_RESOURCE_NAME.equals(name)) {
                    return Collections.enumeration(Collections.singletonList(serviceUrl));
                }
                return super.getResources(name);
            }
        };
    }

    private static @NotNull KekropLifecycleHandle startLifecycle(
            @NotNull Path tempDir,
            @NotNull List<Class<? extends KekropModule>> providers,
            @NotNull KekropModuleRegistry registry)
            throws IOException {
        return KekropLifecycle.start(classLoaderRegistering(tempDir, providers), registry);
    }

    /** Finds a currently-free TCP port for the one scenario that needs a known port before the server
     * opens it (a small, accepted race — the standard "find a free port" test convenience). */
    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static @NotNull HttpResponse<String> get(int port, @NotNull String path)
            throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static @NotNull HttpResponse<String> post(int port, @NotNull String path)
            throws Exception {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build();
        return HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }

    // ---- Scenarios
    // --------------------------------------------------------------------------------

    // Pins: MONITOR-HEALTH-1, MONITOR-HEALTH-2, MONITOR-HEALTH-3, MONITOR-READINESS-4
    @Test
    void readyIsDownUntilEveryModuleReportsReadyThenUp(@TempDir Path tempDir) throws Exception {
        ModuleB.READY.set(false);
        ModuleC.READY.set(false);
        KekropLifecycleHandle handle =
                startLifecycle(
                        tempDir,
                        List.of(CapturingModule.class, ModuleB.class, ModuleC.class),
                        KekropModuleRegistry.builder().build());
        try {
            KekropMonitorModule monitor = new KekropMonitorModule();
            monitor.init(
                    KekropModuleRegistry.builder()
                            .put(KekropMonitorConfig.class, new KekropMonitorConfig(true, 0, 2))
                            .put(KekropRunningModules.class, CapturingModule.captured)
                            .build());
            try {
                int port = monitor.boundPort().orElseThrow();

                HttpResponse<String> live = get(port, "/health/live");
                assertThat(live.statusCode()).isEqualTo(200);
                assertThat(live.body()).isEqualTo("{\"status\":\"UP\"}");

                HttpResponse<String> notReady = get(port, "/health/ready");
                assertThat(notReady.statusCode()).isEqualTo(503);
                assertThat(notReady.body())
                        .matches(
                                "\\{\"status\":\"(UP|DOWN)\",\"checks\":\\{(\"[^\"]+\":\"(UP|DOWN)\",?)+}}");
                assertThat(notReady.body())
                        .contains("\"status\":\"DOWN\"", "\"b\":\"DOWN\"", "\"c\":\"DOWN\"");
                // Nothing but ids and UP/DOWN - never a reason, message, version, host or stack
                // trace.
                assertThat(notReady.body().toLowerCase(Locale.ROOT))
                        .doesNotContain("reason")
                        .doesNotContain("message")
                        .doesNotContain("version")
                        .doesNotContain("host")
                        .doesNotContain("exception")
                        .doesNotContain("stack");

                ModuleB.READY.set(true);
                ModuleC.READY.set(true);

                HttpResponse<String> ready = get(port, "/health/ready");
                assertThat(ready.statusCode()).isEqualTo(200);
                assertThat(ready.body())
                        .contains("\"status\":\"UP\"", "\"b\":\"UP\"", "\"c\":\"UP\"");
            } finally {
                monitor.shutdown();
            }
        } finally {
            handle.shutdown();
        }
    }

    // Pins: MONITOR-READINESS-2
    @Test
    void aHangingModuleIsDownAfterTimeoutAndItsCheckIsNeverStartedTwice(@TempDir Path tempDir)
            throws Exception {
        HangingModule.CALL_COUNT.set(0);
        HangingModule.release = new CountDownLatch(1);
        KekropLifecycleHandle handle =
                startLifecycle(
                        tempDir,
                        List.of(CapturingModule.class, HangingModule.class),
                        KekropModuleRegistry.builder().build());
        try {
            KekropMonitorModule monitor = new KekropMonitorModule();
            monitor.init(
                    KekropModuleRegistry.builder()
                            .put(KekropMonitorConfig.class, new KekropMonitorConfig(true, 0, 1))
                            .put(KekropRunningModules.class, CapturingModule.captured)
                            .build());
            try {
                int port = monitor.boundPort().orElseThrow();

                HttpResponse<String> first = get(port, "/health/ready");
                assertThat(first.statusCode()).isEqualTo(503);
                assertThat(first.body()).contains("\"hanging\":\"DOWN\"");
                assertThat(HangingModule.CALL_COUNT.get()).isEqualTo(1);

                HttpResponse<String> second = get(port, "/health/ready");
                assertThat(second.statusCode()).isEqualTo(503);
                assertThat(second.body()).contains("\"hanging\":\"DOWN\"");
                // Still exactly one call: the second probe reused the in-flight check, never
                // restarted it.
                assertThat(HangingModule.CALL_COUNT.get()).isEqualTo(1);
            } finally {
                HangingModule.release.countDown();
                monitor.shutdown();
            }
        } finally {
            handle.shutdown();
        }
    }

    // Pins: MONITOR-READINESS-3
    @Test
    void aThrowingModuleIsDown(@TempDir Path tempDir) throws Exception {
        KekropLifecycleHandle handle =
                startLifecycle(
                        tempDir,
                        List.of(CapturingModule.class, ThrowingModule.class),
                        KekropModuleRegistry.builder().build());
        try {
            KekropMonitorModule monitor = new KekropMonitorModule();
            monitor.init(
                    KekropModuleRegistry.builder()
                            .put(KekropMonitorConfig.class, new KekropMonitorConfig(true, 0, 2))
                            .put(KekropRunningModules.class, CapturingModule.captured)
                            .build());
            try {
                int port = monitor.boundPort().orElseThrow();

                HttpResponse<String> response = get(port, "/health/ready");
                assertThat(response.statusCode()).isEqualTo(503);
                assertThat(response.body()).contains("\"throwing\":\"DOWN\"");
            } finally {
                monitor.shutdown();
            }
        } finally {
            handle.shutdown();
        }
    }

    // Pins: MONITOR-ROUTING-1, MONITOR-ROUTING-2
    @Test
    void unknownPathIs404AndWrongMethodIs405(@TempDir Path tempDir) throws Exception {
        KekropLifecycleHandle handle =
                startLifecycle(
                        tempDir,
                        List.of(CapturingModule.class),
                        KekropModuleRegistry.builder().build());
        try {
            KekropMonitorModule monitor = new KekropMonitorModule();
            monitor.init(
                    KekropModuleRegistry.builder()
                            .put(KekropMonitorConfig.class, new KekropMonitorConfig(true, 0, 2))
                            .put(KekropRunningModules.class, CapturingModule.captured)
                            .build());
            try {
                int port = monitor.boundPort().orElseThrow();

                assertThat(get(port, "/nope").statusCode()).isEqualTo(404);
                assertThat(get(port, "/health/live/extra").statusCode()).isEqualTo(404);
                assertThat(post(port, "/health/live").statusCode()).isEqualTo(405);
                assertThat(post(port, "/health/ready").statusCode()).isEqualTo(405);
                assertThat(post(port, "/metrics").statusCode()).isEqualTo(405);
            } finally {
                monitor.shutdown();
            }
        } finally {
            handle.shutdown();
        }
    }

    // Pins: MONITOR-METRICS-1
    @Test
    void metricsServesTheKekropMetricsScrapeAndLeavesHealthUnaffected(@TempDir Path tempDir)
            throws Exception {
        KekropLifecycleHandle handle =
                startLifecycle(
                        tempDir,
                        List.of(CapturingModule.class),
                        KekropModuleRegistry.builder().build());
        try {
            KekropMonitorModule monitor = new KekropMonitorModule();
            monitor.init(
                    KekropModuleRegistry.builder()
                            .put(KekropMonitorConfig.class, new KekropMonitorConfig(true, 0, 2))
                            .put(KekropRunningModules.class, CapturingModule.captured)
                            .build());
            try {
                int port = monitor.boundPort().orElseThrow();

                String uniqueName = "kekrop.monitor.test.counter." + System.nanoTime();
                KekropMetrics.counter(uniqueName).increment();
                String prometheusName = uniqueName.replace('.', '_') + "_total";

                HttpResponse<String> metrics = get(port, "/metrics");
                assertThat(metrics.statusCode()).isEqualTo(200);
                assertThat(metrics.headers().firstValue("Content-Type"))
                        .hasValue(KekropMetrics.contentType());
                assertThat(metrics.body()).contains(prometheusName);

                // /health/* is unaffected by serving /metrics.
                HttpResponse<String> live = get(port, "/health/live");
                assertThat(live.statusCode()).isEqualTo(200);
                assertThat(live.body()).isEqualTo("{\"status\":\"UP\"}");
            } finally {
                monitor.shutdown();
            }
        } finally {
            handle.shutdown();
        }
    }

    // Pins: MONITOR-MODULE-3
    @Test
    void boundPortIsEmptyBeforeInitThenReportsTheOsAssignedEphemeralPortTheServerAnswersOn(
            @TempDir Path tempDir) throws Exception {
        KekropLifecycleHandle handle =
                startLifecycle(
                        tempDir,
                        List.of(CapturingModule.class),
                        KekropModuleRegistry.builder().build());
        try {
            KekropMonitorModule monitor = new KekropMonitorModule();
            assertThat(monitor.boundPort()).isEmpty();

            monitor.init(
                    KekropModuleRegistry.builder()
                            .put(KekropMonitorConfig.class, new KekropMonitorConfig(true, 0, 2))
                            .put(KekropRunningModules.class, CapturingModule.captured)
                            .build());
            try {
                assertThat(monitor.boundPort()).isPresent();
                int port = monitor.boundPort().orElseThrow();

                assertThat(port).isPositive().isLessThanOrEqualTo(65535);
                assertThat(get(port, "/health/live").statusCode()).isEqualTo(200);
            } finally {
                monitor.shutdown();
            }
        } finally {
            handle.shutdown();
        }
    }

    // Pins: MONITOR-MODULE-6
    @Test
    void shutdownAfterInitClosesTheServicePort(@TempDir Path tempDir) throws Exception {
        KekropLifecycleHandle handle =
                startLifecycle(
                        tempDir,
                        List.of(CapturingModule.class),
                        KekropModuleRegistry.builder().build());
        try {
            KekropMonitorModule monitor = new KekropMonitorModule();
            monitor.init(
                    KekropModuleRegistry.builder()
                            .put(KekropMonitorConfig.class, new KekropMonitorConfig(true, 0, 2))
                            .put(KekropRunningModules.class, CapturingModule.captured)
                            .build());
            int port = monitor.boundPort().orElseThrow();
            new Socket(InetAddress.getLoopbackAddress(), port).close();

            monitor.shutdown();

            assertThatThrownBy(() -> new Socket(InetAddress.getLoopbackAddress(), port).close())
                    .isInstanceOf(IOException.class);
        } finally {
            handle.shutdown();
        }
    }

    // Pins: MONITOR-MODULE-2
    @Test
    void liveRespondsWhileAnotherModulesInitIsStillRunning(@TempDir Path tempDir) throws Exception {
        GateModule.initEntered = new CountDownLatch(1);
        GateModule.release = new CountDownLatch(1);
        int fixedPort = freePort();

        try (ExecutorService starter = Executors.newSingleThreadExecutor()) {
            KekropModuleRegistry registry =
                    KekropModuleRegistry.builder()
                            .put(
                                    KekropMonitorConfig.class,
                                    new KekropMonitorConfig(true, fixedPort, 2))
                            .build();
            Callable<KekropLifecycleHandle> startCall =
                    () ->
                            startLifecycle(
                                    tempDir,
                                    List.of(KekropMonitorModule.class, GateModule.class),
                                    registry);
            Future<KekropLifecycleHandle> future = starter.submit(startCall);

            // KekropMonitorModule.first() guarantees its own init() - which opens the port - runs
            // before
            // ANY other module's init(); once GateModule reports it has entered init(), the port is
            // already open (kekrop-lifecycle's own KekropLifecycleTest proves the general ordering
            // guarantee - this test only proves kekrop-monitor actually opens the port from
            // init()).
            assertThat(GateModule.initEntered.await(5, TimeUnit.SECONDS)).isTrue();

            HttpResponse<String> live = get(fixedPort, "/health/live");
            assertThat(live.statusCode()).isEqualTo(200);
            assertThat(live.body()).isEqualTo("{\"status\":\"UP\"}");

            GateModule.release.countDown();
            KekropLifecycleHandle handle = future.get(5, TimeUnit.SECONDS);
            handle.shutdown();
        }
    }
}
