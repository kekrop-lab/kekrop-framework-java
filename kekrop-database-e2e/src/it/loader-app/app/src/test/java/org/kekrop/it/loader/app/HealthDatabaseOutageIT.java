package org.kekrop.it.loader.app;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.KekropDatabaseModule;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.it.loader.consumer.LoaderConsumerModule;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.monitor.config.KekropMonitorConfig;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "Database made unreachable": the real PostgreSQL of the
 * {@code database-e2e} CI job is a GitLab CI service and cannot be paused or stopped from a test, so
 * this suite instead routes the loader-started app's own database connection through an in-test {@link
 * TcpForwarder} pointed at the real server. Closing the forwarder severs the app's own connection(s) the
 * same way an actual outage would; re-opening it on the same local port — the app's own {@code
 * KekropDatabaseConfig.url} never changes — proves recovery without a restart.
 */
class HealthDatabaseOutageIT {

    private static final @NotNull Pattern POSTGRES_JDBC_URL =
            Pattern.compile("^jdbc:postgresql://([^:/]+)(?::(\\d+))?(/.*)?$");

    private @Nullable TcpForwarder forwarder;

    @BeforeEach
    void resetConsumerModule() {
        LoaderConsumerModule.reset();
    }

    @AfterEach
    void tearDown() throws IOException {
        try {
            KekropDatabase.get().close();
        } catch (KekropDatabaseException noneOpen) {
            // Already closed by the test itself — the expected case.
        }
        if (forwarder != null) {
            forwarder.stop();
        }
    }

    // Pins DATABASE-E2E-HEALTH-5
    @Test
    void readyReflectsTheDatabaseGoingUnreachableThenReachableAgainThroughAnInTestForwarder() throws Exception {
        LoaderAppConnectionConfig env = LoaderAppConnectionConfig.fromEnvironment();
        Matcher matcher = POSTGRES_JDBC_URL.matcher(env.jdbcUrl());
        assertThat(matcher.matches())
                .as("this scenario's own URL rewriting understands only jdbc:postgresql://host[:port][/rest], "
                        + "got: " + env.jdbcUrl())
                .isTrue();
        String realHost = matcher.group(1);
        int realPort = (matcher.group(2) != null) ? Integer.parseInt(matcher.group(2)) : 5432;
        String pathAndParams = (matcher.group(3) != null) ? matcher.group(3) : "";

        TcpForwarder tcpForwarder = TcpForwarder.start(realHost, realPort);
        forwarder = tcpForwarder;
        String forwardedUrl = "jdbc:postgresql://localhost:" + tcpForwarder.port() + pathAndParams;

        // A throwaway e2e sandbox database — never one holding data nobody can afford to lose (Issue
        // . Named explicitly, never left to the deprecated 8-arg constructor's own
        // silent AUTO default.
        KekropDatabaseConfig databaseConfig = new KekropDatabaseConfig(forwardedUrl, env.user(), env.password(),
                null, KekropDatabaseConfig.DEFAULT_NAME, KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX,
                KekropDatabaseConfig.DEFAULT_POOL_SIZE, KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS,
                SchemaChangesMode.AUTO);
        KekropModuleRegistry registry = KekropModuleRegistry.builder()
                .put(KekropDatabaseConfig.class, databaseConfig)
                .put(KekropMonitorConfig.class, LoaderAppMonitorConfigs.ephemeral())
                .build();

        KekropLifecycleHandle handle = KekropLifecycle.start(getClass().getClassLoader(), registry);
        try {
            int port = HealthProbe.boundMonitorPort(handle);

            assertThat(HealthProbe.get(port, "/health/ready").statusCode())
                    .as("sanity: reachable through the forwarder before it is ever stopped")
                    .isEqualTo(200);

            tcpForwarder.stop();

            HttpResponse<String> down =
                    HealthProbe.pollUntilStatus(port, "/health/ready", 503, Duration.ofSeconds(10));
            assertThat(down.statusCode()).isEqualTo(503);
            assertThat(down.body()).contains("\"" + KekropDatabaseModule.ID + "\":\"DOWN\"");
            assertThat(HealthProbe.get(port, "/health/live").statusCode())
                    .as("liveness must stay UP: the process itself is fine, only the database is down")
                    .isEqualTo(200);

            tcpForwarder.restart();

            HttpResponse<String> up =
                    HealthProbe.pollUntilStatus(port, "/health/ready", 200, Duration.ofSeconds(10));
            assertThat(up.statusCode()).isEqualTo(200);
            assertThat(up.body()).contains("\"" + KekropDatabaseModule.ID + "\":\"UP\"");
        } finally {
            handle.shutdown();
        }
    }
}
