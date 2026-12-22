package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.sql.CommonDataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The contract of the rig's minimal {@link javax.sql.DataSource}, {@link ItDataSource}, against the live
 * rig database: connections served from one JVM-wide pool (bounded physical sessions, distinct sessions
 * while borrowed together), and the handful of other methods answering exactly as documented.
 */
class ItDataSourceIT {

    // Pins DATABASE-IT-FIXTURE-6
    @Test
    @DisplayName(
            "two connections borrowed at once are distinct physical sessions, and closing one leaves the other usable")
    void simultaneouslyBorrowedConnectionsAreDistinctSessions() throws SQLException {
        ItDataSource dataSource = new ItDataSource();

        try (Connection second = dataSource.getConnection()) {
            try (Connection first = dataSource.getConnection()) {
                assertThat(first).isNotSameAs(second);
                assertThat(backendPid(first)).isNotEqualTo(backendPid(second));
            }

            assertThat(second.isValid(5))
                    .as("closing one connection leaves the other usable")
                    .isTrue();
        }
    }

    // Pins DATABASE-IT-FIXTURE-6
    // Pins DATABASE-IT-FIXTURE-7
    @Test
    @DisplayName(
            "borrow-and-close, repeated, is served from the shared pool: never more physical sessions than the pool size")
    void repeatedBorrowAndCloseReusesPooledSessions() throws SQLException {
        ItDataSource dataSource = new ItDataSource();
        Set<Integer> sessions = new HashSet<>();

        for (int i = 0; i < ItDataSource.POOL_SIZE * 3; i++) {
            try (Connection connection = dataSource.getConnection()) {
                assertThat(connection.isValid(5)).isTrue();
                sessions.add(backendPid(connection));
            }
        }

        assertThat(sessions.size()).isBetween(1, ItDataSource.POOL_SIZE);
    }

    // Pins DATABASE-IT-FIXTURE-6
    @Test
    @DisplayName("a second ItDataSource instance serves from the same JVM-wide pool")
    void theDefaultPoolIsSharedAcrossInstances() throws SQLException {
        Set<Integer> sessions = new HashSet<>();

        for (int i = 0; i < ItDataSource.POOL_SIZE * 3; i++) {
            try (Connection connection = new ItDataSource().getConnection()) {
                sessions.add(backendPid(connection));
            }
        }

        assertThat(sessions.size()).isBetween(1, ItDataSource.POOL_SIZE);
    }

    // Pins DATABASE-IT-FIXTURE-2
    @Test
    @DisplayName(
            "a connection whose state cannot be restored on return is aborted, never returned to the pool")
    void aConnectionThatCannotBeRestoredIsAbortedNotPooled() throws SQLException {
        List<String> calls = new ArrayList<>();
        Connection broken =
                (Connection)
                        Proxy.newProxyInstance(
                                Connection.class.getClassLoader(),
                                new Class<?>[] {Connection.class},
                                (proxy, method, args) -> {
                                    switch (method.getName()) {
                                        case "equals":
                                            return proxy == args[0];
                                        case "hashCode":
                                            return System.identityHashCode(proxy);
                                        case "toString":
                                            return "poisoned connection";
                                        default:
                                            break;
                                    }
                                    calls.add(method.getName());
                                    if ("createStatement".equals(method.getName())) {
                                        throw new SQLException("connection is poisoned", "08006");
                                    }
                                    return null;
                                });

        ItDataSource.returnToPool(broken);

        assertThat(calls)
                .as(
                        "the restore fails at its first statement; the connection is aborted, not closed")
                .containsExactly("createStatement", "abort");
    }

    private static int backendPid(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("SELECT pg_backend_pid()")) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    // Pins DATABASE-IT-FIXTURE-6
    @Test
    @DisplayName(
            "getConnection(user, password) ignores its arguments and opens the rig's own connection")
    void getConnectionWithCredentialsIgnoresItsArguments() throws SQLException {
        try (Connection connection =
                new ItDataSource().getConnection("nobody", "not-the-password")) {
            assertThat(connection.isValid(5)).isTrue();
        }
    }

    // Pins DATABASE-IT-FIXTURE-6
    @Test
    @DisplayName(
            "the remaining DataSource methods answer as documented: logger and unwrap refuse, the rest is inert")
    void theRemainingMethodsAnswerAsDocumented() throws SQLException {
        ItDataSource dataSource = new ItDataSource();

        assertThatThrownBy(dataSource::getParentLogger)
                .isInstanceOf(SQLFeatureNotSupportedException.class);
        assertThatThrownBy(() -> dataSource.unwrap(CommonDataSource.class))
                .isInstanceOf(SQLException.class);
        assertThat(dataSource.isWrapperFor(Connection.class)).isFalse();
        assertThat(logWriterOf(dataSource)).isNull();
        assertThat(dataSource.getLoginTimeout()).isZero();

        dataSource.setLogWriter(new PrintWriter(new StringWriter()));
        dataSource.setLoginTimeout(30);

        assertThat(logWriterOf(dataSource)).as("setLogWriter is a no-op").isNull();
        assertThat(dataSource.getLoginTimeout()).as("setLoginTimeout is a no-op").isZero();
    }

    /**
     * Reads the log writer through the {@link CommonDataSource} contract, so the assertions state what the
     * interface reports before and after {@code setLogWriter}, not a value fixed by the rig's class.
     */
    private static @Nullable PrintWriter logWriterOf(@NotNull CommonDataSource source)
            throws SQLException {
        return source.getLogWriter();
    }
}
