package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.core.changelog.AppliedChangeLogEntry;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-database pins of the four runtime change-log methods of {@link PostgresDialect} that {@link
 * ChangeLogRunnerIT} only exercises through the runner: the advisory lock and its counterpart, the history
 * table's creation, the read of every history row and the insert of one.
 */
@ExtendWith(PostgresItExtension.class)
class ChangeLogDialectRuntimeIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    // Pins DATABASE-POSTGRES-CHANGELOG-1.
    @Test
    void lockIsSessionScopedBlocksUntilTheSameKeyIsUnlockedAndIsKeyedByDatabaseNameAndPrefix(
            Connection holder) throws Exception {
        try (ExecutorService executor = Executors.newSingleThreadExecutor();
                Connection other = ItDatabaseSettings.open()) {
            try {
                exercise(holder, other, executor);
            } finally {
                // close() on the executor waits for its task; a task still blocked on the lock must
                // be
                // interrupted first or a failing assertion would hang the test instead of
                // reporting.
                executor.shutdownNow();
            }
        }
    }

    private static void exercise(
            @NotNull Connection holder,
            @NotNull Connection other,
            @NotNull ExecutorService executor)
            throws Exception {
        DIALECT.lockChangeLog(holder, "app-db", "p_");

        assertThat(tryAdvisoryLock(other, "app-db:p_"))
                .as("same key is held by the first session")
                .isFalse();
        assertThat(tryAdvisoryLock(other, "other-db:p_")).as("another database name").isTrue();
        assertThat(tryAdvisoryLock(other, "app-db:q_")).as("another prefix").isTrue();
        advisoryUnlock(other, "other-db:p_");
        advisoryUnlock(other, "app-db:q_");

        Future<?> blocked =
                executor.submit(() -> {
                    DIALECT.lockChangeLog(other, "app-db", "p_");
                    return null;
                });
        assertThatThrownBy(() -> blocked.get(500, TimeUnit.MILLISECONDS))
                .isInstanceOf(TimeoutException.class);

        DIALECT.unlockChangeLog(holder, "app-db", "p_");

        blocked.get(10, TimeUnit.SECONDS);
        DIALECT.unlockChangeLog(other, "app-db", "p_");
        assertThat(tryAdvisoryLock(holder, "app-db:p_")).as("released by unlockChangeLog").isTrue();
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-1, DATABASE-CORE-RUNNER-4.
    @Test
    void lockIsReleasedWhenTheHoldingSessionEnds(Connection observer) throws Exception {
        try (Connection holder = ItDatabaseSettings.open()) {
            DIALECT.lockChangeLog(holder, "app-db", "ends_");
            assertThat(tryAdvisoryLock(observer, "app-db:ends_")).isFalse();
        }

        // Closing the client socket does not release the lock synchronously: the server backend
        // notices
        // the disconnect and releases its locks while exiting, a moment after close() returns.
        // Block on the
        // server (pg_advisory_lock under a bounded lock_timeout) until the key becomes acquirable
        // instead of asserting once.
        assertThat(awaitAdvisoryLock(observer, "app-db:ends_", Duration.ofSeconds(10)))
                .as("released once the holding session ended")
                .isTrue();
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-3.
    @Test
    void ensureHistoryTableCreatesThePrefixedSchemaHistoryTableOnceAndIsIdempotent(
            Connection connection) throws SQLException {
        DIALECT.ensureChangeLogHistoryTable(connection, "app_");
        DIALECT.recordChangeLogApplied(connection, "app_", "keep-me", "sum", false);
        DIALECT.ensureChangeLogHistoryTable(connection, "app_");

        assertThat(columnShape(connection, "app_schema_history", "id"))
                .containsExactly("text", "NO", null);
        assertThat(columnShape(connection, "app_schema_history", "checksum"))
                .containsExactly("text", "NO", null);
        assertThat(columnShape(connection, "app_schema_history", "applied_at"))
                .satisfies(shape -> {
                    assertThat(shape.get(0)).isEqualTo("timestamp with time zone");
                    assertThat(shape.get(1)).isEqualTo("NO");
                    assertThat(shape.get(2)).isEqualTo("now()");
                });
        assertThat(columnShape(connection, "app_schema_history", "baseline"))
                .containsExactly("boolean", "NO", "false");
        assertThat(primaryKeyColumns(connection, "app_schema_history")).containsExactly("id");
        assertThat(tableNames(connection)).containsExactly("app_schema_history");
        assertThat(DIALECT.appliedChangeLogEntries(connection, "app_"))
                .extracting(AppliedChangeLogEntry::id)
                .as("the second ensure call leaves the existing rows alone")
                .containsExactly("keep-me");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-5, DATABASE-POSTGRES-CHANGELOG-6.
    @Test
    void recordedRowsAreAllReadBackWithTheDatabaseGeneratedTimestampAndOnlyFromTheirOwnPrefix(
            Connection connection) throws SQLException {
        DIALECT.ensureChangeLogHistoryTable(connection, "app_");
        DIALECT.ensureChangeLogHistoryTable(connection, "other_");
        Instant before = Instant.now().minus(Duration.ofMinutes(1));

        DIALECT.recordChangeLogApplied(connection, "app_", "release-1", "sum-1", false);
        DIALECT.recordChangeLogApplied(connection, "app_", "entry-2", "sum-2", true);
        DIALECT.recordChangeLogApplied(connection, "other_", "foreign-entry", "sum-x", false);

        List<AppliedChangeLogEntry> entries = DIALECT.appliedChangeLogEntries(connection, "app_");

        assertThat(entries)
                .extracting(AppliedChangeLogEntry::id)
                .containsExactlyInAnyOrder("release-1", "entry-2");
        assertThat(entries)
                .extracting(AppliedChangeLogEntry::checksum)
                .containsExactlyInAnyOrder("sum-1", "sum-2");
        AppliedChangeLogEntry second =
                entries.stream().filter(e -> e.id().equals("entry-2")).findFirst().orElseThrow();
        AppliedChangeLogEntry first =
                entries.stream().filter(e -> e.id().equals("release-1")).findFirst().orElseThrow();
        assertThat(second.baseline()).isTrue();
        assertThat(first.baseline()).isFalse();
        assertThat(entries)
                .allSatisfy(entry ->
                        assertThat(entry.appliedAt())
                                .isAfter(before)
                                .isBefore(Instant.now().plus(Duration.ofMinutes(1))));
        assertThat(DIALECT.appliedChangeLogEntries(connection, "other_"))
                .extracting(AppliedChangeLogEntry::id)
                .containsExactly("foreign-entry");
    }

    // ------------------------------------------------------------------------------------------------

    private static boolean tryAdvisoryLock(@NotNull Connection connection, @NotNull String key)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement("SELECT pg_try_advisory_lock(hashtext(?)::bigint)")) {
            statement.setString(1, key);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getBoolean(1);
            }
        }
    }

    /**
     * Blocks on the server until the key is acquired or {@code lock_timeout} expires. Event-driven: the
     * call returns as soon as the holding backend releases the lock, no client-side polling.
     */
    private static boolean awaitAdvisoryLock(
            @NotNull Connection connection, @NotNull String key, @NotNull Duration timeout)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET lock_timeout = " + timeout.toMillis());
        }
        try (PreparedStatement statement =
                connection.prepareStatement("SELECT pg_advisory_lock(hashtext(?)::bigint)")) {
            statement.setString(1, key);
            statement.execute();
            return true;
        } catch (SQLException e) {
            // 55P03 = lock_not_available: the lock_timeout expired while the key was still held.
            if ("55P03".equals(e.getSQLState())) {
                return false;
            }
            throw e;
        } finally {
            // lock_timeout is a session setting of a connection the testkit hands out; restore it.
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET lock_timeout = DEFAULT");
            }
        }
    }

    private static void advisoryUnlock(@NotNull Connection connection, @NotNull String key)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement("SELECT pg_advisory_unlock(hashtext(?)::bigint)")) {
            statement.setString(1, key);
            statement.execute();
        }
    }

    /** {@code data_type}, {@code is_nullable} and {@code column_default} of one column. */
    private static @NotNull List<String> columnShape(
            @NotNull Connection connection, @NotNull String table, @NotNull String column)
            throws SQLException {
        String sql =
                "SELECT data_type, is_nullable, column_default FROM information_schema.columns "
                        + "WHERE table_schema = current_schema() AND table_name = ? AND column_name = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            statement.setString(2, column);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).as("column %s.%s exists", table, column).isTrue();
                List<String> shape = new ArrayList<>();
                shape.add(rows.getString(1));
                shape.add(rows.getString(2));
                shape.add(rows.getString(3));
                return shape;
            }
        }
    }

    private static @NotNull List<String> primaryKeyColumns(
            @NotNull Connection connection, @NotNull String table) throws SQLException {
        String sql =
                "SELECT a.attname FROM pg_catalog.pg_index i "
                        + "JOIN pg_catalog.pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = ANY(i.indkey) "
                        + "WHERE i.indisprimary AND i.indrelid = ?::regclass ORDER BY a.attnum";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            try (ResultSet rows = statement.executeQuery()) {
                List<String> columns = new ArrayList<>();
                while (rows.next()) {
                    columns.add(rows.getString(1));
                }
                return columns;
            }
        }
    }

    private static @NotNull List<String> tableNames(@NotNull Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT table_name FROM information_schema.tables "
                                        + "WHERE table_schema = current_schema() ORDER BY table_name")) {
            List<String> names = new ArrayList<>();
            while (rows.next()) {
                names.add(rows.getString(1));
            }
            return names;
        }
    }
}
