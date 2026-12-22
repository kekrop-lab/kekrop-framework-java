package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.database.testkit.KekropTestkitException;

/**
 * A failure of the fingerprint read or of the data reset fails the test with a
 * {@link KekropTestkitException} naming the JDBC URL, and never falls back to the full path.
 *
 * <p>The fixture is driven by hand (its callbacks, over a minimal {@link ExtensionContext}), because a
 * failure of its own {@code beforeEach} cannot be asserted from inside the test it fails. Both failures
 * are forced on the real server with no production seam: the fixture's reset connection is terminated
 * from another session; and a data reset is made to wait on a table lock held by another session and is
 * then cancelled by a third.
 */
class DataResetFailureIT {

    /** An {@link ExtensionContext} that is nothing but the store the fixture keeps its database in. */
    private static @NotNull ExtensionContext context() {
        Map<Object, Object> values = new HashMap<>();
        ExtensionContext.Store store =
                (ExtensionContext.Store)
                        Proxy.newProxyInstance(
                                DataResetFailureIT.class.getClassLoader(),
                                new Class<?>[] {ExtensionContext.Store.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "put" -> values.put(args[0], args[1]);
                                            case "get" -> values.get(args[0]);
                                            case "remove" -> values.remove(args[0]);
                                            default ->
                                                    throw new UnsupportedOperationException(
                                                            method.getName());
                                        });
        return (ExtensionContext)
                Proxy.newProxyInstance(
                        DataResetFailureIT.class.getClassLoader(),
                        new Class<?>[] {ExtensionContext.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("getStore")) {
                                return store;
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
    }

    // Pins DATABASE-TESTKIT-FIXTURE-15
    @Test
    void failedFingerprintReadFailsTheTestNamingTheUrlAndDoesNotFallBackToTheFullPath()
            throws SQLException {
        String table = "drffp_" + DataResetItSupport.ENTITY;
        KekropDatabaseExtension fixture =
                DataResetItSupport.fixture("kekrop-it-datareset-fail-fingerprint", "drffp_");
        ExtensionContext context = context();
        fixture.beforeAll(context);
        try (Connection probe = fixture.settings().openConnection()) {
            // The first test of the key takes the full path and records the schema.
            fixture.beforeEach(context);
            fixture.afterEach(context);
            long oidBefore = DataResetItSupport.oid(fixture, table);
            assertThat(oidBefore).isPositive();

            // Nothing is open but the fixture's reset connection (beforeAll opened it) and this
            // probe,
            // so ending every other backend of the database ends the reset connection.
            try (Statement statement = probe.createStatement()) {
                statement.execute(
                        "SELECT pg_terminate_backend(pid) FROM pg_stat_activity "
                                + "WHERE datname = current_database() AND pid <> pg_backend_pid()");
            }

            assertThatThrownBy(() -> fixture.beforeEach(context))
                    .isInstanceOf(KekropTestkitException.class)
                    .hasMessageContaining(fixture.settings().jdbcUrl())
                    .hasCauseInstanceOf(SQLException.class);
            assertThat(DataResetItSupport.oid(fixture, table))
                    .as("no fallback: the schema was not rebuilt")
                    .isEqualTo(oidBefore);
        } finally {
            fixture.afterAll(context);
        }
    }

    // Pins DATABASE-TESTKIT-FIXTURE-15
    // Pins DATABASE-TESTKIT-DATARESET-1
    @Test
    void failedDataResetFailsTheTestNamingTheUrlAndDoesNotFallBackToTheFullPath() throws Exception {
        String table = "drftr_" + DataResetItSupport.ENTITY;
        KekropDatabaseExtension fixture =
                DataResetItSupport.fixture("kekrop-it-datareset-fail-truncate", "drftr_");
        ExtensionContext context = context();
        try (ExecutorService canceller = Executors.newSingleThreadExecutor()) {
            fixture.beforeAll(context);
            try (Connection holder = fixture.settings().openConnection()) {
                fixture.beforeEach(context);
                fixture.afterEach(context);
                long oidBefore = DataResetItSupport.oid(fixture, table);
                assertThat(oidBefore).isPositive();

                // This session holds a lock the truncate cannot get, so the data reset waits on it
                // ...
                holder.setAutoCommit(false);
                try (Statement statement = holder.createStatement()) {
                    statement.execute("LOCK TABLE " + table + " IN ACCESS SHARE MODE");
                }
                // ... until a third session cancels exactly that waiting statement.
                Future<String> cancelled =
                        canceller.submit(() -> cancelWaitingStatement(fixture, table));

                assertThatThrownBy(() -> fixture.beforeEach(context))
                        .isInstanceOf(KekropTestkitException.class)
                        .hasMessageContaining(fixture.settings().jdbcUrl())
                        .hasCauseInstanceOf(SQLException.class);
                assertThat(cancelled.get(5, TimeUnit.SECONDS))
                        .as("the statement the data reset was waiting with when it was cancelled")
                        .startsWith("TRUNCATE");

                holder.rollback();
                assertThat(DataResetItSupport.oid(fixture, table))
                        .as("no fallback: the schema was not rebuilt")
                        .isEqualTo(oidBefore);
            } finally {
                canceller.shutdownNow();
                fixture.afterAll(context);
            }
        }
    }

    /**
     * Polls for the backend that waits for a lock on the given table and cancels it; returns the statement
     * it was waiting with, or {@code ""} when none shows up in time.
     *
     * <p>The waiter is found by its lock ({@code pg_locks}: a relation lock on this table that is not
     * granted), not by {@code wait_event_type} alone, and its statement is read by pid in a separate query
     * afterwards. Reading the text and the wait state in one {@code pg_stat_activity} row is racy: the text
     * comes from a status snapshot taken when the poll starts and the wait event is read live, so a poll
     * that lands while the reset is still listing its tables reports the listing's text for a session that
     * has by then blocked on the truncate. The text is read before the cancel, which returns the session
     * to idle.
     */
    private static @NotNull String cancelWaitingStatement(
            @NotNull KekropDatabaseExtension fixture, @NotNull String table) throws Exception {
        try (Connection session = fixture.settings().openConnection();
                PreparedStatement waiter =
                        session.prepareStatement(
                                "SELECT pid FROM pg_locks "
                                        + "WHERE NOT granted AND locktype = 'relation' AND relation = to_regclass(?)::oid "
                                        + "AND pid <> pg_backend_pid()");
                PreparedStatement statementOf =
                        session.prepareStatement(
                                "SELECT query FROM pg_stat_activity WHERE pid = ?");
                PreparedStatement cancel =
                        session.prepareStatement("SELECT pg_cancel_backend(?)")) {
            waiter.setString(1, "public." + table);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            while (System.nanoTime() < deadline) {
                int pid = 0;
                try (ResultSet rows = waiter.executeQuery()) {
                    if (rows.next()) {
                        pid = rows.getInt(1);
                    }
                }
                if (pid != 0) {
                    String query = "";
                    statementOf.setInt(1, pid);
                    try (ResultSet rows = statementOf.executeQuery()) {
                        if (rows.next()) {
                            query = rows.getString(1);
                        }
                    }
                    cancel.setInt(1, pid);
                    cancel.execute();
                    return query;
                }
                // Bounded wait between polls; parkNanos returns early on an interrupt
                // (shutdownNow), which
                // is surfaced the way Thread.sleep did, so a cancelled poll stops at once.
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(100));
                if (Thread.interrupted()) {
                    throw new InterruptedException("the statement poll was cancelled");
                }
            }
            return "";
        }
    }
}
