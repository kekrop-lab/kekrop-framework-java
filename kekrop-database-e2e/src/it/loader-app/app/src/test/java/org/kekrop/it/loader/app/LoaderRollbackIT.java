package org.kekrop.it.loader.app;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.it.loader.consumer.LoaderConsumerModule;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleException;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.monitor.config.KekropMonitorConfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * — "the one that justifies this Task existing at
 * all": the second module's {@code init} throws, and this suite proves, against a REAL PostgreSQL,
 * that (a) startup aborts naming the failing module, (b) the ORIGINAL exception instance is what
 * reaches the caller (identity, not merely message/type equality), and (c) the database is ACTUALLY
 * closed — verified by observing the real server's own {@code pg_stat_activity}, never by trusting a
 * flag or a boolean field. This is the exact failure the filing consumer hit: a failed second module's
 * {@code init} leaving a live connection pool behind.
 */
class LoaderRollbackIT {

    private Connection monitorConnection;

    @BeforeEach
    void setUp() throws SQLException {
        LoaderConsumerModule.reset();
        LoaderAppConnectionConfig env = LoaderAppConnectionConfig.fromEnvironment();
        // A connection INDEPENDENT of anything KekropDatabase/ConnectionPool ever touches, opened
        // straight through the JDBC driver — the "real server" vantage point this test measures from.
        monitorConnection = DriverManager.getConnection(env.jdbcUrl(), env.user(), env.password());
    }

    @AfterEach
    void tearDown() throws SQLException {
        try {
            KekropDatabase.get().close();
        } catch (KekropDatabaseException noneOpen) {
            // Expected: the rollback below already closed it.
        }
        monitorConnection.close();
    }

    // Pins DATABASE-E2E-LOADER-6
    @Test
    void aFailedSecondModuleInitAbortsStartupPropagatesTheOriginalFailureAndActuallyClosesTheDatabase()
            throws SQLException, InterruptedException {
        int baselineConnections = LoaderAppServerProbe.countBackendConnections(monitorConnection);

        RuntimeException simulatedFailure =
                new IllegalStateException("simulated consumer module init failure");
        LoaderConsumerModule.failNextInitWith(simulatedFailure);

        KekropDatabaseConfig config = LoaderAppDatabaseConfigs.fromEnvironment();
        KekropModuleRegistry registry = KekropModuleRegistry.builder()
                .put(KekropDatabaseConfig.class, config)
                // Kekrop-monitor is now on this classpath too (a runtime dependency of this
                // sandbox's app module) and is discovered exactly like the other two — monitor.port=0
                // so this rollback scenario never binds the real default port 8081.
                .put(KekropMonitorConfig.class, LoaderAppMonitorConfigs.ephemeral())
                .build();

        KekropLifecycleException thrown = catchLifecycleException(registry);

        // (a) startup aborts, naming the failing module.
        assertThat(thrown.getMessage())
                .as("the failure must name the module that actually failed")
                .contains(LoaderConsumerModule.ID)
                .contains("failed to initialize");

        // (b) the ORIGINAL exception instance is what reaches the caller — identity, not a
        // reconstructed lookalike. LoaderConsumerModule records the exact instance it threw before
        // throwing it, so this is a real identity check, not a message/type comparison.
        assertThat(thrown.getCause())
                .as("the cause must be the EXACT instance init() threw, never a copy or a rewrap")
                .isSameAs(simulatedFailure)
                .isSameAs(LoaderConsumerModule.lastThrownFailure());

        // The consumer module's own init ran exactly once (it is the one that failed) and was never
        // "rolled back" itself (it never started) — only the database, which came up before it, is
        // rolled back.
        assertThat(LoaderConsumerModule.initCount()).isEqualTo(1);
        assertThat(LoaderConsumerModule.shutdownCount())
                .as("the module whose own init() failed is never itself shut down — there is nothing "
                        + "on it to roll back")
                .isEqualTo(0);

        // The database module WAS initialized (it comes up first) and must have been rolled back:
        // deregistered from the static registry...
        assertThatThrownBy(KekropDatabase::get)
                .as("the database must be deregistered after rollback")
                .isInstanceOf(KekropDatabaseException.class);

        // ...and, the real oracle demands: actually closed against the REAL server, not
        // merely forgotten by an in-memory map. ConnectionPool#closeAll() aborts synchronously, so this
        // should already hold; the short poll only absorbs the server's own time to notice.
        LoaderAppServerProbe.awaitBackendConnectionCount(
                monitorConnection, baselineConnections, Duration.ofSeconds(5));
    }

    private static @NotNull KekropLifecycleException catchLifecycleException(
            @NotNull KekropModuleRegistry registry) {
        try {
            KekropLifecycle.start(LoaderRollbackIT.class.getClassLoader(), registry);
        } catch (KekropLifecycleException e) {
            return e;
        }
        throw new AssertionError("KekropLifecycle.start(...) was expected to throw KekropLifecycleException "
                + "but returned normally.");
    }
}
