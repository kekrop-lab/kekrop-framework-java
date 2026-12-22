package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.logging.Logger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The schema reset's own contract: {@code DROP SCHEMA IF
 * EXISTS public CASCADE} and {@code CREATE SCHEMA public} as <b>two separate statements</b>, never one
 * semicolon-joined string.
 *
 * <p><b>Why this is testable with no database at all.</b> The claim under test is about what is sent
 * over JDBC, not about what PostgreSQL does with it — so the oracle is a recording {@link Connection} at
 * the JDBC boundary, which {@code stack/java/testing.md} names as exactly the kind of boundary a double
 * is permitted at. The double is hand-written rather than a Mockito mock, and it is deliberately
 * <b>strict</b>: every method other than the handful this class is allowed to call throws, so "the reset
 * touches nothing else on the caller's connection" is asserted by construction rather than by a separate
 * negative assertion that could quietly stop covering new calls.
 */
class SchemaResetTest {

    private static final String DROP = "DROP SCHEMA IF EXISTS public CASCADE";
    private static final String CREATE = "CREATE SCHEMA public";

    // Pins DATABASE-TESTKIT-RESET-1
    @Test
    @DisplayName("the reset is two separate statements, in order, neither of them semicolon-joined")
    void resetsAsTwoSeparateStatements() throws SQLException {
        RecordingConnection recording = new RecordingConnection();

        SchemaReset.resetPublicSchema(recording.connection());

        assertThat(recording.executed).containsExactly(DROP, CREATE);
        assertThat(recording.executed).noneMatch(sql -> sql.contains(";"));
    }

    // Pins DATABASE-TESTKIT-RESET-2
    @Test
    @DisplayName("the statement it opened is closed; the caller's own connection is not")
    void closesItsStatementButNeverTheCallersConnection() throws SQLException {
        RecordingConnection recording = new RecordingConnection();

        SchemaReset.resetPublicSchema(recording.connection());

        assertThat(recording.statementClosed).isTrue();
        assertThat(recording.connectionClosed).isFalse();
    }

    // Pins DATABASE-TESTKIT-RESET-2
    @Test
    @DisplayName(
            "on a caller-owned connection the driver's own SQLException is propagated unchanged")
    void propagatesTheDriversExceptionOnACallerOwnedConnection() {
        SQLException failure = new SQLException("permission denied for schema public");
        RecordingConnection recording = new RecordingConnection();
        recording.failOn(CREATE, failure);

        assertThatThrownBy(() -> SchemaReset.resetPublicSchema(recording.connection()))
                .isSameAs(failure);
        assertThat(recording.executed).containsExactly(DROP, CREATE);
    }

    // Pins DATABASE-TESTKIT-RESET-2
    @Test
    @DisplayName("a failing DROP is propagated unchanged too, and the CREATE is not attempted")
    void aFailingDropIsPropagatedUnchanged() {
        SQLException failure = new SQLException("must be owner of schema public");
        RecordingConnection recording = new RecordingConnection();
        recording.failOn(DROP, failure);

        assertThatThrownBy(() -> SchemaReset.resetPublicSchema(recording.connection()))
                .isSameAs(failure);
        assertThat(recording.executed).containsExactly(DROP);
        assertThat(recording.statementClosed).isTrue();
        assertThat(recording.connectionClosed).isFalse();
    }

    // Pins DATABASE-TESTKIT-RESET-3
    @Test
    @DisplayName(
            "the settings overload opens its own connection, resets the schema and closes that connection")
    void theSettingsOverloadOpensResetsAndClosesItsOwnConnection() throws SQLException {
        RecordingConnection recording = new RecordingConnection();
        RedirectingDriver driver = new RedirectingDriver(recording.connection());
        DriverManager.registerDriver(driver);
        try {
            SchemaReset.resetPublicSchema(
                    new ConnectionSettings(RedirectingDriver.URL, null, null));
        } finally {
            DriverManager.deregisterDriver(driver);
        }

        assertThat(driver.connects).isEqualTo(1);
        assertThat(recording.executed).containsExactly(DROP, CREATE);
        assertThat(recording.connectionClosed)
                .as("the connection it opened is its own to close")
                .isTrue();
    }

    // Pins DATABASE-TESTKIT-RESET-3
    @Test
    @DisplayName(
            "a reset that fails after connecting is wrapped with the documented message and the cause")
    void aFailedResetIsWrappedWithTheUrlAndTheDriverMessage() throws SQLException {
        SQLException failure = new SQLException("permission denied for schema public");
        RecordingConnection recording = new RecordingConnection();
        recording.failOn(DROP, failure);
        RedirectingDriver driver = new RedirectingDriver(recording.connection());
        DriverManager.registerDriver(driver);
        try {
            assertThatThrownBy(() ->
                            SchemaReset.resetPublicSchema(
                                    new ConnectionSettings(RedirectingDriver.URL, null, null)))
                    .isInstanceOf(KekropTestkitException.class)
                    .hasMessage(
                            "Could not reset the 'public' schema of "
                                    + RedirectingDriver.URL
                                    + ": permission denied for schema public")
                    .hasCause(failure);
        } finally {
            DriverManager.deregisterDriver(driver);
        }

        assertThat(recording.connectionClosed).isTrue();
    }

    // Pins DATABASE-TESTKIT-RESET-3
    @Test
    @DisplayName(
            "an unreachable database names the JDBC URL, so 'connection refused' has an address")
    void unreachableDatabaseNamesTheJdbcUrl() {
        ConnectionSettings settings =
                new ConnectionSettings("jdbc:kekrop-testkit-no-such-driver:reset", null, null);

        assertThatThrownBy(() -> SchemaReset.resetPublicSchema(settings))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("jdbc:kekrop-testkit-no-such-driver:reset")
                .hasMessageContaining("public")
                .hasCauseInstanceOf(SQLException.class);
    }

    // Pins DATABASE-TESTKIT-RESET-1
    // Pins DATABASE-TESTKIT-RESET-3
    @Test
    @DisplayName("null arguments are refused at the boundary rather than dereferenced")
    // Both calls pass null INTENTIONALLY to a @NotNull parameter to assert the fail-fast
    // Objects.requireNonNull rejection - the precedent (INFRA-SUPPRESS-9) for a deliberate
    // null-rejection test: an isNotNull guard here would be nonsensical, since the null is the
    // point.
    @SuppressWarnings("DataFlowIssue")
    void nullArgumentsAreRefused() {
        assertThatThrownBy(() -> SchemaReset.resetPublicSchema((ConnectionSettings) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("settings");
        assertThatThrownBy(() -> SchemaReset.resetPublicSchema((Connection) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("connection");
    }

    /**
     * A strict recording double for the JDBC pair the reset uses. Anything beyond {@code
     * createStatement()} / {@code Statement.execute(String)} / {@code Statement.close()} /
     * {@code Connection.close()} throws, so an unnoticed extra call on the caller's connection fails the
     * test instead of passing silently.
     */
    private static final class RecordingConnection implements InvocationHandler {

        private final List<String> executed = new ArrayList<>();
        private boolean statementClosed;
        private boolean connectionClosed;
        private String failingSql;
        private SQLException failure;

        private void failOn(String sql, SQLException thrown) {
            this.failingSql = sql;
            this.failure = thrown;
        }

        private Connection connection() {
            return (Connection)
                    Proxy.newProxyInstance(
                            getClass().getClassLoader(), new Class<?>[] {Connection.class}, this);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws SQLException {
            return switch (method.getName()) {
                case "createStatement" -> statement();
                case "close" -> {
                    connectionClosed = true;
                    yield null;
                }
                case "toString" -> "RecordingConnection";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default ->
                        throw new UnsupportedOperationException(
                                "SchemaReset must not call Connection." + method.getName() + "()");
            };
        }

        private Statement statement() {
            return (Statement)
                    Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[] {Statement.class},
                            this::invokeOnStatement);
        }

        private Object invokeOnStatement(Object proxy, Method method, Object[] args)
                throws SQLException {
            return switch (method.getName()) {
                case "execute" -> {
                    String sql = (String) args[0];
                    executed.add(sql);
                    if (sql.equals(failingSql)) {
                        throw failure;
                    }
                    yield Boolean.FALSE;
                }
                case "close" -> {
                    statementClosed = true;
                    yield null;
                }
                case "toString" -> "RecordingStatement";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default ->
                        throw new UnsupportedOperationException(
                                "SchemaReset must not call Statement." + method.getName() + "()");
            };
        }
    }

    /**
     * A {@link Driver} that hands back one prepared connection for its own URL scheme and answers
     * {@code null} for any other URL, so it can never intercept a connect meant for a real driver.
     * Registered with {@link DriverManager} for the duration of one test only.
     */
    private static final class RedirectingDriver implements Driver {

        private static final String PREFIX = "jdbc:kekrop-testkit-reset:";
        private static final String URL = PREFIX + "db";

        private final Connection connection;
        private int connects;

        private RedirectingDriver(Connection connection) {
            this.connection = connection;
        }

        @Override
        public Connection connect(String url, Properties info) {
            if (!acceptsURL(url)) {
                return null;
            }
            connects++;
            return connection;
        }

        @Override
        public boolean acceptsURL(String url) {
            return url != null && url.startsWith(PREFIX);
        }

        @Override
        public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
            return new DriverPropertyInfo[0];
        }

        @Override
        public int getMajorVersion() {
            return 1;
        }

        @Override
        public int getMinorVersion() {
            return 0;
        }

        @Override
        public boolean jdbcCompliant() {
            return false;
        }

        @Override
        public Logger getParentLogger() throws SQLFeatureNotSupportedException {
            throw new SQLFeatureNotSupportedException(
                    "RedirectingDriver has no java.util.logging parent");
        }
    }
}
