package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A connection the rig's shared pool hands out has the session state of a fresh connect, whatever the
 * previous borrower changed ({@code DATABASE-IT-FIXTURE-1}), and nothing a borrower leaves behind
 * survives its {@code close()}.
 *
 * <p>Order-independent and leaving the shared pool clean: each test dirties connections it borrowed,
 * hands them back through the pool's own return path, and checks the state of the connections it
 * borrows next; whatever it still holds is restored in a {@code finally}.
 */
// Pins DATABASE-IT-FIXTURE-1
class PostgresItExtensionSessionStateIT {

    @Test
    @DisplayName(
            "every connection borrowed after a dirty return has fresh-connect autocommit, isolation, read-only flag, settings, temp tables and locks")
    void everyBorrowedConnectionIsInFreshConnectState() throws SQLException {
        List<Connection> held = new ArrayList<>();
        try {
            // Dirty every connection of the pool: the next borrows cannot avoid a dirtied one.
            for (int i = 0; i < ItDataSource.POOL_SIZE; i++) {
                held.add(ItDataSource.borrow());
            }
            for (Connection connection : held) {
                dirty(connection);
            }
            closeAll(held);

            for (int i = 0; i < ItDataSource.POOL_SIZE; i++) {
                held.add(ItDataSource.borrow());
            }
            for (Connection connection : held) {
                assertFreshConnectState(connection);
            }
        } finally {
            closeAll(held);
        }
    }

    @Test
    @DisplayName(
            "a connection returned with an open transaction on a public table holds no lock afterwards")
    void aReturnedOpenTransactionHoldsNoLock() throws SQLException {
        try (Connection setup = ItDataSource.borrow();
                Statement statement = setup.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS return_reset_probe");
            statement.execute("CREATE TABLE return_reset_probe (id int)");
        }
        try (Connection leaker = ItDataSource.borrow()) {
            leaker.setAutoCommit(false);
            try (Statement statement = leaker.createStatement()) {
                // Takes an ACCESS SHARE lock that lasts until the transaction ends.
                statement.executeQuery("SELECT count(*) FROM return_reset_probe").close();
            }
        }

        // The lock would block this statement until lock_timeout; a physical connection of its own
        // shows what the pool's idle connections hold.
        try (Connection other = ItDatabaseSettings.open();
                Statement statement = other.createStatement()) {
            statement.execute("SET lock_timeout = 3000");
            statement.execute("DROP TABLE return_reset_probe");
        }
    }

    @Test
    @DisplayName(
            "an explicit BEGIN left open under autocommit, even an aborted one, is rolled back on the next borrow")
    void anExplicitBeginUnderAutocommitIsRolledBack() throws SQLException {
        try (Connection leaker = ItDataSource.borrow();
                Statement statement = leaker.createStatement()) {
            statement.execute("BEGIN");
            // A failing statement leaves the transaction aborted: every further command is refused.
            try {
                statement.execute("SELECT 1/0");
            } catch (SQLException expected) {
                assertThat(expected.getSQLState()).isEqualTo("22012");
            }
        }

        List<Connection> held = new ArrayList<>();
        try {
            for (int i = 0; i < ItDataSource.POOL_SIZE; i++) {
                held.add(ItDataSource.borrow());
            }
            for (Connection connection : held) {
                assertThat(scalar(connection, "SELECT 1")).isEqualTo("1");
            }
        } finally {
            closeAll(held);
        }
    }

    private static void dirty(@NotNull Connection connection) throws SQLException {
        connection.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        connection.setAutoCommit(false);
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TEMP TABLE session_state_marker (id int)");
            // The backend pid as the key: every dirtied session takes its own lock.
            statement.execute("SELECT pg_advisory_lock(pg_backend_pid())");
            statement.execute("SET search_path TO pg_catalog");
            statement.execute("SET lock_timeout = 1234");
            statement.execute("SET default_transaction_read_only = on");
        }
        // The read-only flag cannot change inside a transaction: commit, set it, then leave a new
        // (read-only) transaction open, the way a test that forgot to finish it would.
        connection.commit();
        connection.setReadOnly(true);
        try (Statement statement = connection.createStatement()) {
            statement.execute("SELECT 1");
        }
    }

    private static void assertFreshConnectState(@NotNull Connection connection)
            throws SQLException {
        assertThat(connection.getAutoCommit()).isTrue();
        assertThat(connection.isReadOnly()).isFalse();
        assertThat(connection.getTransactionIsolation())
                .isEqualTo(Connection.TRANSACTION_READ_COMMITTED);
        assertThat(scalar(connection, "SHOW search_path")).isEqualTo("\"$user\", public");
        assertThat(scalar(connection, "SHOW lock_timeout")).isEqualTo("0");
        assertThat(scalar(connection, "SHOW default_transaction_read_only")).isEqualTo("off");
        assertThat(scalar(connection, "SELECT to_regclass('pg_temp.session_state_marker')"))
                .isNull();
        assertThat(
                        scalar(
                                connection,
                                "SELECT count(*)::text FROM pg_locks WHERE locktype = 'advisory'"
                                        + " AND pid = pg_backend_pid()"))
                .isEqualTo("0");
    }

    private static void closeAll(@NotNull List<Connection> connections) throws SQLException {
        SQLException first = null;
        for (Connection connection : connections) {
            try {
                connection.close();
            } catch (SQLException failure) {
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            }
        }
        connections.clear();
        if (first != null) {
            throw first;
        }
    }

    private static String scalar(@NotNull Connection connection, @NotNull String sql)
            throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getString(1);
        }
    }
}
