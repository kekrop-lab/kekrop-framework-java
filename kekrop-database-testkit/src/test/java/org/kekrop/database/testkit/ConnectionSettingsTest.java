package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Properties;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The value carrier's own contracts: a usable URL, a password that never reaches a log line, and — since
 * — the one branch {@link ConnectionSettings#openConnection} exists to stop every consumer
 * re-deriving: whether credentials are sent to the driver at all.
 *
 * <p><b>Why the connect branch is testable with no database.</b> The claim under test is about what
 * reaches the JDBC driver, not about what a database does with it — so the oracle is a recording {@link
 * Driver} registered with {@link DriverManager} for the duration of one test, which {@code
 * stack/java/testing.md} names as exactly the kind of boundary a double is permitted at. The {@link
 * Connection} it hands back is deliberately <b>strict</b>: every method beyond {@code close} and
 * {@code isClosed} throws, so "the method opens the connection and touches nothing on it" is asserted
 * by construction rather than by a separate negative assertion that could quietly stop covering new
 * calls. Same shape, and the same reasoning, as {@code SchemaResetTest}'s recording connection.
 */
class ConnectionSettingsTest {

    private RecordingDriver driver;

    @BeforeEach
    void registerRecordingDriver() throws SQLException {
        driver = new RecordingDriver();
        DriverManager.registerDriver(driver);
    }

    @AfterEach
    void deregisterRecordingDriver() throws SQLException {
        DriverManager.deregisterDriver(driver);
    }

    // Pins DATABASE-TESTKIT-SETTINGS-1
    @Test
    @DisplayName("a blank JDBC URL is rejected where it is written")
    void blankUrlIsRejected() {
        assertThatThrownBy(() -> new ConnectionSettings("  ", "user", "password"))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining("jdbcUrl must not be blank");
    }

    // Pins DATABASE-TESTKIT-SETTINGS-1
    @Test
    @DisplayName("a null user and password are legitimate: credentials may live in the URL")
    void credentialsAreOptional() {
        ConnectionSettings settings =
                new ConnectionSettings("jdbc:postgresql://localhost/db", null, null);

        assertThat(settings.user()).isNull();
        assertThat(settings.password()).isNull();
    }

    // Pins DATABASE-TESTKIT-SETTINGS-2
    @Test
    @DisplayName("toString() masks the password but keeps every other component readable")
    void toStringMasksThePassword() {
        ConnectionSettings settings =
                new ConnectionSettings("jdbc:postgresql://localhost/db", "user", "s3cr3t");

        assertThat(settings)
                .asString()
                .contains("jdbc:postgresql://localhost/db")
                .contains("user=user")
                .contains("password=***")
                .doesNotContain("s3cr3t");
    }

    // Pins DATABASE-TESTKIT-SETTINGS-2
    @Test
    @DisplayName("toString() distinguishes 'no password' from a masked one")
    void toStringKeepsNullPasswordDistinguishable() {
        assertThat(new ConnectionSettings("jdbc:postgresql://localhost/db", "user", null))
                .asString()
                .contains("password=null");
    }

    // Pins DATABASE-TESTKIT-SETTINGS-3
    @Test
    @DisplayName("openConnection() sends the URL and both credentials when a user is set")
    void openConnectionSendsBothCredentials() throws SQLException {
        ConnectionSettings settings =
                new ConnectionSettings(RecordingDriver.URL, "kekrop", "s3cr3t");

        try (Connection connection = settings.openConnection()) {
            assertThat(connection).isNotNull();
        }

        assertThat(driver.lastUrl).isEqualTo(RecordingDriver.URL);
        assertThat(driver.lastInfo)
                .containsOnlyKeys("user", "password")
                .containsEntry("user", "kekrop")
                .containsEntry("password", "s3cr3t");
    }

    // Pins DATABASE-TESTKIT-SETTINGS-3
    @Test
    @DisplayName("no user and no password: no credentials are sent")
    void openConnectionSendsNoCredentialsWithoutAUser() throws SQLException {
        ConnectionSettings settings = new ConnectionSettings(RecordingDriver.URL, null, null);

        settings.openConnection().close();

        // This input does NOT distinguish the two DriverManager overloads — it would pass with the
        // branch deleted, because DriverManager omits a null user and a null password independently
        // and
        // hands the driver an empty Properties either way. It is here to pin the plain trust-auth
        // shape;
        // the branch's own oracle is the (no user, a password) test below.
        assertThat(driver.lastInfo).isEmpty();
    }

    // Pins DATABASE-TESTKIT-SETTINGS-3
    @Test
    @DisplayName(
            "a password with no user sends nothing: a password without a user is not credentials")
    void openConnectionSendsNothingWhenAPasswordHasNoUser() throws SQLException {
        ConnectionSettings settings = new ConnectionSettings(RecordingDriver.URL, null, "s3cr3t");

        settings.openConnection().close();

        // THE oracle for the user == null branch, and the only input that is one: delete the
        // ternary in
        // openConnection() and this assertion sees {password=s3cr3t} — a password sent with no user
        // beside it, contradicting this record's own "password ... meaningless when user is null".
        assertThat(driver.lastInfo).isEmpty();
    }

    // Pins DATABASE-TESTKIT-SETTINGS-3
    @Test
    @DisplayName("a user with no password sends the user alone — trust auth needs no password")
    void openConnectionSendsTheUserAloneWhenThereIsNoPassword() throws SQLException {
        ConnectionSettings settings = new ConnectionSettings(RecordingDriver.URL, "kekrop", null);

        settings.openConnection().close();

        assertThat(driver.lastInfo).containsOnlyKeys("user").containsEntry("user", "kekrop");
    }

    // Pins DATABASE-TESTKIT-SETTINGS-4
    @Test
    @DisplayName("the connection comes back open: closing it is the caller's own act")
    void openConnectionHandsBackAnOpenConnectionTheCallerCloses() throws SQLException {
        ConnectionSettings settings =
                new ConnectionSettings(RecordingDriver.URL, "kekrop", "s3cr3t");

        Connection connection = settings.openConnection();
        assertThat(connection.isClosed()).isFalse();

        connection.close();
        assertThat(connection.isClosed()).isTrue();
    }

    // Pins DATABASE-TESTKIT-SETTINGS-4
    @Test
    @DisplayName("no driver accepts the URL: DriverManager's SQLException comes out unwrapped")
    void openConnectionDoesNotWrapANoSuitableDriverFailure() {
        // Deliberately NOT "the driver's own exception": no registered driver accepts this URL, so
        // Driver.connect is never called and what surfaces is DriverManager's own "No suitable
        // driver
        // found". The property under test is that it is not wrapped in KekropTestkitException.
        ConnectionSettings settings =
                new ConnectionSettings("jdbc:kekrop-testkit-no-such-driver:open", null, null);

        assertThatThrownBy(settings::openConnection)
                .isInstanceOf(SQLException.class)
                .isNotInstanceOf(KekropTestkitException.class);
    }

    // Pins DATABASE-TESTKIT-SETTINGS-4
    @Test
    @DisplayName("the driver's own SQLException reaches the caller unchanged, same instance")
    void openConnectionPropagatesTheDriversOwnExceptionUnchanged() {
        SQLException boom = new SQLException("password authentication failed for user \"kekrop\"");
        driver.failWith(boom);
        ConnectionSettings settings =
                new ConnectionSettings(RecordingDriver.URL, "kekrop", "wrong");

        // isSameAs, not isInstanceOf: the @throws contract says "propagated unchanged", and only
        // identity shows that nothing wrapped, re-created or re-messaged it on the way out.
        assertThatThrownBy(settings::openConnection).isSameAs(boom);
    }

    /**
     * A recording {@link Driver} for the one URL scheme these tests use, registered and deregistered per
     * test. It answers {@code null} for any other URL, as {@link Driver#connect} requires, so it can
     * never intercept a connect attempt meant for a real driver.
     */
    private static final class RecordingDriver implements Driver {

        private static final String PREFIX = "jdbc:kekrop-testkit-recording:";
        private static final String URL = PREFIX + "settings";

        private String lastUrl;
        private Properties lastInfo;
        private SQLException failure;

        /** Makes the next accepted {@code connect} throw {@code e}, the way a real driver refuses. */
        private void failWith(SQLException e) {
            this.failure = e;
        }

        @Override
        public Connection connect(String url, Properties info) throws SQLException {
            if (!acceptsURL(url)) {
                return null;
            }
            if (failure != null) {
                throw failure;
            }
            lastUrl = url;
            // A copy, not the instance itself: DriverManager owns the Properties it passes in, and
            // an
            // assertion read afterwards must see what this connect attempt was actually given.
            lastInfo = new Properties();
            lastInfo.putAll(info);
            return connection();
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
                    "RecordingDriver has no java.util.logging parent");
        }

        private Connection connection() {
            // The closed flag belongs to the connection, not to the driver that minted it: this
            // factory
            // returns a new proxy per connect(), so a flag held here would make one connection's
            // close() answer isClosed() for every other one — the SchemaResetTest shape this class
            // cites as its model keeps the flag on the recording connection for the same reason.
            boolean[] closed = new boolean[1];
            return (Connection)
                    Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[] {Connection.class},
                            (proxy, method, args) ->
                                    invokeOnConnection(closed, proxy, method, args));
        }

        private Object invokeOnConnection(
                boolean[] closed, Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "close" -> {
                    closed[0] = true;
                    yield null;
                }
                case "isClosed" -> closed[0];
                case "toString" -> "RecordingConnection";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default ->
                        throw new UnsupportedOperationException(
                                "ConnectionSettings.openConnection() must not call Connection."
                                        + method.getName()
                                        + "()");
            };
        }
    }

    // Pins DATABASE-TESTKIT-SETTINGS-1
    @Test
    @DisplayName(
            "a null JDBC URL is a NullPointerException and the blank-URL message is the documented one")
    @SuppressWarnings(
            "DataFlowIssue") // the null URL is the point: it must be refused, not tolerated
    void nullUrlIsRefusedAndBlankUrlHasTheDocumentedMessage() {
        assertThatThrownBy(() -> new ConnectionSettings(null, "user", "password"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ConnectionSettings("", "user", "password"))
                .isInstanceOf(KekropTestkitException.class)
                .hasMessage("ConnectionSettings.jdbcUrl must not be blank.");
    }

    // Pins DATABASE-TESTKIT-SETTINGS-1
    @Test
    @DisplayName("it is a value: equal components make equal settings")
    void equalComponentsMakeEqualSettings() {
        assertThat(new ConnectionSettings("jdbc:postgresql://localhost/db", "user", "password"))
                .isEqualTo(
                        new ConnectionSettings(
                                "jdbc:postgresql://localhost/db", "user", "password"))
                .hasSameHashCodeAs(
                        new ConnectionSettings(
                                "jdbc:postgresql://localhost/db", "user", "password"));
    }

    // Pins DATABASE-TESTKIT-SETTINGS-2
    @Test
    @DisplayName("toString() has exactly the documented shape with and without a password")
    void toStringHasTheDocumentedShape() {
        assertThat(
                        new ConnectionSettings("jdbc:postgresql://localhost/db", "user", "s3cr3t")
                                .toString())
                .isEqualTo(
                        "ConnectionSettings[jdbcUrl=jdbc:postgresql://localhost/db, user=user, password=***]");
        assertThat(
                        new ConnectionSettings("jdbc:postgresql://localhost/db", "user", null)
                                .toString())
                .isEqualTo(
                        "ConnectionSettings[jdbcUrl=jdbc:postgresql://localhost/db, user=user, password=null]");
    }

    // Pins DATABASE-TESTKIT-SETTINGS-4
    @Test
    @DisplayName("each call opens a new physical connection")
    void eachCallOpensANewConnection() throws SQLException {
        ConnectionSettings settings =
                new ConnectionSettings(RecordingDriver.URL, "kekrop", "s3cr3t");

        try (Connection first = settings.openConnection();
                Connection second = settings.openConnection()) {
            assertThat(first).isNotNull().isNotSameAs(second);
        }
    }
}
