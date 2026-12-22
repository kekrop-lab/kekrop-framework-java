package org.kekrop.it.loader.app;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.it.loader.consumer.LoaderConsumerModule;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.monitor.config.KekropMonitorConfig;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * own end-to-end oracle for runtime half: {@code
 * KekropLifecycle.start(...)}'s startup log of effective settings ({@code KekropConfigStartupLog}, Task,
 * against the real {@code database.*}/{@code monitor.*} descriptors this loader-app sandbox's own
 * {@code app} module declares on its runtime classpath (the latter reachable because
 * made {@code kekrop-monitor} a runtime dependency of this module).
 * <p>
 * {@code app/src/test/resources/kekrop.properties} (the FILE step) and {@code app/pom.xml}'s own
 * failsafe {@code environmentVariables} (the ENVIRONMENT step, {@code DATABASE_POOL_SIZE=7}) together
 * exercise all three precedence steps on this one real classpath — never provable this way by {@code
 * kekrop-lifecycle}'s own unit suite ({@code KekropConfigStartupLogTest}), which drives {@code
 * KekropConfigStartupLog.log(...)} against hand-built {@code Properties}/environment maps, not a real
 * classpath assembled from real artifacts.
 */
class ConfigStartupLogIT {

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
            // Already closed by the test itself - the expected case.
        }
    }

    // Pins DATABASE-E2E-CONFIG-3
    // Pins DATABASE-E2E-CONFIG-4
    // Pins DATABASE-E2E-CONFIG-5
    @Test
    void effectiveSettingsAreLoggedWithSourceSecretsAreMaskedAndAMisspelledKeyWarnsWithoutFailingStartup() {
        KekropModuleRegistry registry = KekropModuleRegistry.builder()
                .put(KekropDatabaseConfig.class, LoaderAppDatabaseConfigs.fromEnvironment())
                .put(KekropMonitorConfig.class, LoaderAppMonitorConfigs.ephemeral())
                .build();
        RecordingLog log = new RecordingLog();

        KekropLifecycleHandle handle = KekropLifecycle.start(getClass().getClassLoader(), registry);
        try {
            // Scenario: database.url/database.password are flagged secret and the fixture kekrop.properties
            // supplies a real-looking value for both - the startup log must mask them, never show them
            // in the clear, anywhere.
            assertThat(log.infoLines())
                    .as("database.url masked")
                    .contains("config[database]: database.url = **** (kekrop.properties)");
            assertThat(log.infoLines())
                    .as("database.password masked")
                    .contains("config[database]: database.password = **** (kekrop.properties)");
            // Search the WHOLE captured log, every level - RecordingLog captures info and warn
            // as two separate lists, and this test also exercises the unknown-key-warning path, so an
            // info-only scan would prove only "never in clear in the info channel", not "never in clear,
            // anywhere in the captured log".
            List<String> everyCapturedLine = new ArrayList<>(log.infoLines());
            everyCapturedLine.addAll(log.warnLines());
            assertThat(everyCapturedLine)
                    .as("the real secret value must never appear in the log, masked or not")
                    .noneMatch(line -> line.contains("fixture-secret-password-never-shown")
                            || line.contains("config-discoverability-fixture-host"));

            // Scenario: every declared key, its effective value and its source - the ENVIRONMENT step
            // (app/pom.xml's own DATABASE_POOL_SIZE=7), the FILE step (kekrop.properties's own
            // database.schema-changes=auto) and the DEFAULT step (every key neither one supplies),
            // all exercised together on this one real classpath.
            assertThat(log.infoLines()).contains(
                    "config[database]: database.pool-size = 7 (environment)",
                    "config[database]: database.schema-changes = auto (kekrop.properties)",
                    "config[database]: database.user =  (default)",
                    "config[database]: database.dialect =  (default)",
                    "config[database]: database.name = default (default)",
                    "config[database]: database.table-name-prefix = kekrop_ (default)",
                    "config[database]: database.schema-drop-orphans = true (default)",
                    "config[monitor]: monitor.enabled = true (default)",
                    "config[monitor]: monitor.port = 8081 (default)",
                    "config[monitor]: monitor.check-timeout-seconds = 2 (default)");

            // Scenario: kekrop.properties's own misspelled key (monitor.check-timeot-seconds, a typo of
            // monitor.check-timeout-seconds) is declared by no module's descriptor - it must warn,
            // naming the file and the key, without aborting startup.
            assertThat(log.warnLines())
                    .as("unknown-key warning for the misspelled key")
                    .anySatisfy(line -> assertThat(line)
                            .contains("unknown key 'monitor.check-timeot-seconds'")
                            .contains("kekrop.properties")
                            .contains("declared by no module"));
        } finally {
            handle.shutdown();
        }

        // Scenario's other half: startup actually succeeded despite the misspelled key and its warning -
        // the consumer-shaped module's own init() ran, exactly once, the same signal
        // LoaderStartupAndShutdownIT already relies on for "startup completed".
        assertThat(LoaderConsumerModule.initCount()).isEqualTo(1);
    }
}
