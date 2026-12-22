package org.kekrop.it.loader.app;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.KekropDatabaseModule;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.it.loader.consumer.LoaderConsumerModule;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.monitor.config.KekropMonitorConfig;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * own end-to-end oracle for {@code kekrop-monitor}'s health endpoints,
 * exercised against this rig's already-existing loader-started app and a real PostgreSQL:
 * {@code kekrop-monitor} is now a RUNTIME dependency of that app, ordered {@link
 * org.kekrop.lifecycle.KekropModule#first} — so its service port answers from the very start of
 * startup and only closes at the very end of shutdown, exactly the window this suite exercises.
 *
 * <p>Scenario 1 ("during startup") needs a deterministic window in which some OTHER module's own {@code
 * init}/{@code shutdown} is still running while the monitor already answers — {@link
 * LoaderConsumerModule}'s gate pair ({@code armInitGate}/{@code armShutdownGate}) supplies
 * that window without any artificial sleep, mirroring {@code kekrop-monitor}'s own {@code GateModule}
 * test double (oracle).
 */
class HealthEndpointsIT {

    @BeforeEach
    void resetConsumerModule() {
        LoaderConsumerModule.reset();
    }

    @AfterEach
    void deregisterAnyStillOpenDatabase() {
        // Belt-and-suspenders, same convention as every other *IT in this rig: an assertion failure
        // mid-test must not leave "default" registered for the next test/class sharing this JVM
        // (forkCount=1, reuseForks=true).
        try {
            KekropDatabase.get().close();
        } catch (KekropDatabaseException noneOpen) {
            // Already closed by the test itself — the expected case.
        }
    }

    /**
     * {@code /health/live} answers {@code 200} while {@code /health/ready}
     * answers {@code 503}, for as long as a module ordered after the database is still inside its own
     * {@code init} — proven with the database module actually up (its own {@code init} already ran,
     * since the consumer-shaped module comes up after it) but the aggregate still DOWN because the
     * gate-holding module has not reported ready yet.
     */
    // Pins DATABASE-E2E-HEALTH-2
    @Test
    void liveIsUpAndReadyIsDownWhileAnotherModuleIsStillInitializing() throws Exception {
        LoaderConsumerModule.armInitGate();
        int fixedPort = HealthProbe.freePort();

        KekropModuleRegistry registry = KekropModuleRegistry.builder()
                .put(KekropDatabaseConfig.class, LoaderAppDatabaseConfigs.fromEnvironment())
                .put(KekropMonitorConfig.class, new KekropMonitorConfig(true, fixedPort,
                        KekropMonitorConfig.DEFAULT_CHECK_TIMEOUT_SECONDS))
                .build();

        ExecutorService starter = Executors.newSingleThreadExecutor();
        try {
            Future<KekropLifecycleHandle> starting = starter.submit(
                    () -> KekropLifecycle.start(getClass().getClassLoader(), registry));

            assertThat(LoaderConsumerModule.awaitInitEntered(Duration.ofSeconds(10)))
                    .as("the consumer-shaped module's own init() must actually have been entered before "
                            + "this test polls the health endpoints")
                    .isTrue();

            HttpResponse<String> live = HealthProbe.get(fixedPort, "/health/live");
            assertThat(live.statusCode()).isEqualTo(200);
            assertThat(live.body()).isEqualTo("{\"status\":\"UP\"}");

            HttpResponse<String> ready = HealthProbe.get(fixedPort, "/health/ready");
            assertThat(ready.statusCode()).isEqualTo(503);
            assertThat(ready.body())
                    .contains("\"status\":\"DOWN\"")
                    .contains("\"" + LoaderConsumerModule.ID + "\":\"DOWN\"")
                    .contains("\"" + KekropDatabaseModule.ID + "\":\"UP\"");

            LoaderConsumerModule.releaseInitGate();
            KekropLifecycleHandle handle = starting.get(10, TimeUnit.SECONDS);
            try {
                HttpResponse<String> readyAfterStartup = HealthProbe.pollUntilStatus(
                        fixedPort, "/health/ready", 200, Duration.ofSeconds(10));
                assertThat(readyAfterStartup.statusCode())
                        .as("ready must reach 200 once the gated module finally reports ready")
                        .isEqualTo(200);
            } finally {
                handle.shutdown();
            }
        } finally {
            starter.shutdown();
        }
    }

    /**
     * scope points 2 and 5: once every module has started, {@code /health/ready} answers
     * {@code 200} naming every module {@code UP} by id, and the body carries nothing beyond ids and
     * UP/DOWN — no reason, message, version, host or stack trace.
     */
    // Pins DATABASE-E2E-HEALTH-3
    @Test
    void readyIsUpWithEveryModuleNamedAndTheBodyCarriesNothingButIdsAndStatus() throws Exception {
        KekropModuleRegistry registry = KekropModuleRegistry.builder()
                .put(KekropDatabaseConfig.class, LoaderAppDatabaseConfigs.fromEnvironment())
                .put(KekropMonitorConfig.class, LoaderAppMonitorConfigs.ephemeral())
                .build();

        KekropLifecycleHandle handle = KekropLifecycle.start(getClass().getClassLoader(), registry);
        try {
            int port = HealthProbe.boundMonitorPort(handle);

            HttpResponse<String> ready = HealthProbe.get(port, "/health/ready");
            assertThat(ready.statusCode()).isEqualTo(200);
            assertThat(ready.body())
                    .contains("\"status\":\"UP\"")
                    .contains("\"" + LoaderConsumerModule.ID + "\":\"UP\"")
                    .contains("\"" + KekropDatabaseModule.ID + "\":\"UP\"");
            assertThat(ready.body().toLowerCase(Locale.ROOT))
                    .doesNotContain("reason").doesNotContain("message").doesNotContain("version")
                    .doesNotContain("host").doesNotContain("exception").doesNotContain("stack");
        } finally {
            handle.shutdown();
        }
    }

    /**
     * once shutdown begins, {@code /health/ready} answers {@code 503}. The
     * consumer-shaped module shuts down FIRST in the reverse order (it is the only non-run-first
     * module), so gating its own {@code shutdown} — which flips {@link LoaderConsumerModule#ready}
     * to {@code false} before blocking — gives a deterministic window in which the whole app is
     * genuinely mid-teardown yet the monitor's own port (last to close, being run-first) still answers.
     */
    // Pins DATABASE-E2E-HEALTH-4
    @Test
    void readyAnswers503OnceShutdownBegins() throws Exception {
        KekropModuleRegistry registry = KekropModuleRegistry.builder()
                .put(KekropDatabaseConfig.class, LoaderAppDatabaseConfigs.fromEnvironment())
                .put(KekropMonitorConfig.class, LoaderAppMonitorConfigs.ephemeral())
                .build();

        KekropLifecycleHandle handle = KekropLifecycle.start(getClass().getClassLoader(), registry);
        int port = HealthProbe.boundMonitorPort(handle);
        assertThat(HealthProbe.get(port, "/health/ready").statusCode())
                .as("sanity: ready before shutdown begins")
                .isEqualTo(200);

        LoaderConsumerModule.armShutdownGate();
        ExecutorService stopper = Executors.newSingleThreadExecutor();
        try {
            Future<?> stopping = stopper.submit(handle::shutdown);

            assertThat(LoaderConsumerModule.awaitShutdownEntered(Duration.ofSeconds(10)))
                    .as("the consumer-shaped module's own shutdown() must actually have been entered "
                            + "before this test polls the health endpoint")
                    .isTrue();

            HttpResponse<String> duringShutdown = HealthProbe.get(port, "/health/ready");
            assertThat(duringShutdown.statusCode()).isEqualTo(503);
            assertThat(duringShutdown.body()).contains("\"" + LoaderConsumerModule.ID + "\":\"DOWN\"");

            LoaderConsumerModule.releaseShutdownGate();
            stopping.get(10, TimeUnit.SECONDS);
        } finally {
            stopper.shutdown();
        }
    }
}
