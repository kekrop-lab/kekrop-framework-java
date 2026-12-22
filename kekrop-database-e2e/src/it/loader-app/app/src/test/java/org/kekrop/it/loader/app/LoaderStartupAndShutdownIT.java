package org.kekrop.it.loader.app;

import java.util.List;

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
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleLoader;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.monitor.KekropMonitorModule;
import org.kekrop.monitor.config.KekropMonitorConfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * own end-to-end oracle for the happy path (scope points 1, 2, 4, 6): a real
 * application classpath assembled from two genuinely SEPARATE Maven artifacts — this sandbox's own
 * {@code app} module and the sibling {@code consumer-module} — started by a SINGLE {@link
 * KekropLifecycle#start} call against a real PostgreSQL.
 *
 * <p><b>addition: a third participant, {@link KekropMonitorModule}.</b> This
 * sandbox's {@code app} module now depends on {@code kekrop-monitor} as a RUNTIME dependency (never
 * test-scope), so {@link KekropModuleLoader#load} discovers it here exactly like the other two — this
 * suite's own assertions are updated for three modules, in {@link KekropMonitorModule}'s own {@code
 * first} order (monitor, then the database, then the consumer-shaped module) rather than reworked into
 * a second suite, since the ordering claim this class already tests is only strengthened by a run-first
 * third participant. {@code monitor.port=0} throughout ({@link LoaderAppMonitorConfigs#ephemeral}):
 * this suite never asserts anything about the health endpoints themselves — that is {@code
 * HealthEndpointsIT}'s own job — only that the module comes up/down in the right place.
 */
class LoaderStartupAndShutdownIT {

    @BeforeEach
    void resetConsumerModule() {
        LoaderConsumerModule.reset();
    }

    @AfterEach
    void deregisterAnyStillOpenDatabase() {
        // Belt-and-suspenders: an assertion failure mid-test must not leave "default" registered for
        // the next test/class sharing this JVM (forkCount=1, reuseForks=true).
        try {
            KekropDatabase.get().close();
        } catch (KekropDatabaseException noneOpen) {
            // Already closed by the test itself — the expected case.
        }
    }

    /**
     * one {@link KekropLifecycle#start} call starts both modules, in the
     * order {@code after} demands — the consumer-shaped module observes an ALREADY-OPEN database
     * inside its own {@code init}, measured (not assumed) via a real {@link KekropDatabase#get} call
     * made from inside {@link LoaderConsumerModule#init}.
     *
     * <p>Scope point 2 ("extensibility is the point") is proven, not merely asserted in a comment, by
     * {@link #consumerModuleIsDiscoveredByPlainServiceLoaderWithNoCentralRegistrationList} below:
     * this test's own call to {@link KekropLifecycle#start} passes only a class loader and a registry —
     * never a module list — and yet both modules come up, correctly ordered.
     *
     * <p>Scope point 6: the resolved set and the derived startup order are asserted directly against
     * what {@link KekropLifecycle} actually logged, via {@link RecordingLog} — never merely
     * assumed from the returned {@link KekropLifecycleHandle#startupOrder} alone, since that log line
     * is the Issue's own stated defence against an unexpected participant.
     *
     * <p>Scope point 4 is exercised by the same test's second half: {@link KekropLifecycleHandle#shutdown}
     * drives the reverse of the derived order and actually closes the database — checked here both by
     * the handle's own log lines and by {@link KekropDatabase#get} failing afterward (registry
     * deregistration is {@link KekropDatabase#close}'s own documented contract); the stronger,
     * real-server verification of an actual closed connection is's own concern,
     * covered by {@link LoaderRollbackIT}.
     */
    // Pins DATABASE-E2E-LOADER-4
    @Test
    void oneCallStartsAllThreeModulesInOrderAndShutdownReversesIt() {
        KekropDatabaseConfig config = LoaderAppDatabaseConfigs.fromEnvironment();
        KekropModuleRegistry registry = KekropModuleRegistry.builder()
                .put(KekropDatabaseConfig.class, config)
                .put(KekropMonitorConfig.class, LoaderAppMonitorConfigs.ephemeral())
                .build();
        RecordingLog log = new RecordingLog();

        KekropLifecycleHandle handle =
                KekropLifecycle.start(getClass().getClassLoader(), registry);
        try {
            List<KekropModule> startupOrder = handle.startupOrder();
            assertThat(startupOrder)
                    .as("exactly the three participating modules, nothing enumerated by this test")
                    .hasSize(3);
            assertThat(startupOrder.get(0))
                    .as("the monitor comes up first: it is a run-first module")
                    .isInstanceOf(KekropMonitorModule.class);
            assertThat(startupOrder.get(1))
                    .as("the database comes up second: it declares no after() of its own")
                    .isInstanceOf(KekropDatabaseModule.class);
            assertThat(startupOrder.get(2))
                    .as("the consumer-shaped module comes up third: it declares after(KekropDatabaseModule)")
                    .isInstanceOf(LoaderConsumerModule.class);

            assertThat(LoaderConsumerModule.initCount()).isEqualTo(1);
            assertThat(LoaderConsumerModule.databaseWasOpenDuringLastInit())
                    .as("the consumer-shaped module's own init() must observe an ALREADY-OPEN database, "
                            + "measured via a real KekropDatabase.get() call from inside init() itself")
                    .isTrue();

            // Scope point 6: the log names every module AND their derived order, unconditionally.
            assertThat(log.infoLines())
                    .anySatisfy(line -> assertThat(line)
                            .as("the resolved-set line must name every module id")
                            .contains("Resolved 3 module(s)")
                            .contains(KekropMonitorModule.ID)
                            .contains(KekropDatabaseModule.ID)
                            .contains(LoaderConsumerModule.ID));
            assertThat(log.infoLines())
                    .anySatisfy(line -> assertThat(line)
                            .as("the startup-order line must name the monitor, then the database, then "
                                    + "the consumer module")
                            .contains("Startup order")
                            .containsSubsequence(
                                    KekropMonitorModule.ID, KekropDatabaseModule.ID, LoaderConsumerModule.ID));
        } finally {
            handle.shutdown();
        }

        // shutdown ran, in the reverse of the derived order.
        assertThat(LoaderConsumerModule.shutdownCount()).isEqualTo(1);
        assertThat(log.infoLines())
                .as("shutdown must be logged in the REVERSE of the startup order: consumer first, "
                        + "database next, the run-first monitor last")
                .containsSubsequence(
                        "Shutting down module '" + LoaderConsumerModule.ID + "'.",
                        "Shutting down module '" + KekropDatabaseModule.ID + "'.",
                        "Shutting down module '" + KekropMonitorModule.ID + "'.");

        // The database is actually gone from the static registry (KekropDatabase.close()'s own
        // documented contract) — the real-server connection proof is LoaderRollbackIT's own concern.
        assertThatThrownBy(KekropDatabase::get).isInstanceOf(KekropDatabaseException.class);
    }

    /**
     * made observable rather than merely asserted in a comment: {@link
     * KekropModuleLoader#load} — the exact discovery step {@link KekropLifecycle#start} itself uses
     * internally — takes ONLY a {@link ClassLoader}, never a module list. Calling it directly and
     * finding {@code consumer-module}'s own {@link LoaderConsumerModule} in the result proves that this
     * consumer-shaped module, which lives in a completely separate Maven artifact from every {@code
     * kekrop-*} framework module, needed no framework change and no central registration edit to
     * participate — it is discovered purely through its own {@code META-INF/services} entry.
     */
    // Pins DATABASE-E2E-LOADER-5
    @Test
    void consumerModuleIsDiscoveredByPlainServiceLoaderWithNoCentralRegistrationList() {
        List<KekropModule> discovered = KekropModuleLoader.load(getClass().getClassLoader());

        assertThat(discovered)
                .as("discovery took only a ClassLoader — no module class was named by this call site")
                .hasSize(3)
                .anySatisfy(module -> assertThat(module).isInstanceOf(KekropDatabaseModule.class))
                .anySatisfy(module -> assertThat(module).isInstanceOf(LoaderConsumerModule.class))
                .anySatisfy(module -> assertThat(module).isInstanceOf(KekropMonitorModule.class));
    }
}
