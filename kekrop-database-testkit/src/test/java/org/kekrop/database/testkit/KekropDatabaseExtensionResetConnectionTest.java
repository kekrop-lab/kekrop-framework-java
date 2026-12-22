package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * The reset connection of one test class, counted at the JDBC boundary with no database: a fake driver
 * answers a private URL scheme with recording connections, and the extension's own callbacks are driven
 * with a stand-in context.
 *
 * <p>The fake connections only run statements. Everything else, including what {@code
 * KekropDatabase.open} needs, fails, so {@code beforeEach} throws after the reset, which is the only part
 * under test here; the helper below lets that failure pass. The reset connections are told apart from
 * any the opened database might use by the {@code DROP SCHEMA} they run.
 */
class KekropDatabaseExtensionResetConnectionTest {

    private static final @NotNull String URL = "jdbc:qa961reset:db";
    private static final @NotNull String URL_VAR = "QA961_JDBC_URL";

    // Pins DATABASE-TESTKIT-FIXTURE-1
    // Pins DATABASE-TESTKIT-FIXTURE-2
    @Test
    @DisplayName("beforeAll opens one reset connection for the class and leaves it open")
    void beforeAllOpensOneResetConnectionThatStaysOpen() throws SQLException {
        CountingDriver driver = new CountingDriver();
        DriverManager.registerDriver(driver);
        try {
            KekropDatabaseExtension extension = extension();

            extension.beforeAll(context());

            try {
                assertThat(driver.connections).as("connections opened by beforeAll").hasSize(1);
                assertThat(driver.connections.getFirst().closed)
                        .as("it stays open for the tests")
                        .isFalse();
            } finally {
                extension.afterAll(context());
            }
        } finally {
            DriverManager.deregisterDriver(driver);
        }
    }

    // Pins DATABASE-TESTKIT-FIXTURE-2
    @Test
    @DisplayName("three tests of one class reset the schema through the same single connection")
    void everyBeforeEachResetsThroughTheSameConnection() throws SQLException {
        CountingDriver driver = new CountingDriver();
        DriverManager.registerDriver(driver);
        try {
            KekropDatabaseExtension extension = extension();
            extension.beforeAll(context());

            try {
                beforeEachIgnoringTheUnopenableDatabase(extension);
                beforeEachIgnoringTheUnopenableDatabase(extension);
                beforeEachIgnoringTheUnopenableDatabase(extension);

                assertThat(driver.connections.stream().filter(connection -> connection.resets > 0))
                        .as("connections that ran the schema reset")
                        .hasSize(1);
                assertThat(
                                driver.connections.stream()
                                        .mapToInt(connection -> connection.resets)
                                        .sum())
                        .as("the schema was reset once per test")
                        .isEqualTo(3);
            } finally {
                extension.afterAll(context());
            }
        } finally {
            DriverManager.deregisterDriver(driver);
        }
    }

    // Pins DATABASE-TESTKIT-FIXTURE-1
    // Pins DATABASE-TESTKIT-FIXTURE-2
    @Test
    @DisplayName("afterAll closes the class's reset connection")
    void afterAllClosesTheResetConnection() throws SQLException {
        CountingDriver driver = new CountingDriver();
        DriverManager.registerDriver(driver);
        try {
            KekropDatabaseExtension extension = extension();
            extension.beforeAll(context());
            beforeEachIgnoringTheUnopenableDatabase(extension);
            List<RecordedConnection> resetters =
                    driver.connections.stream()
                            .filter(connection -> connection.resets > 0)
                            .toList();
            boolean openUntilAfterAll = resetters.size() == 1 && !resetters.getFirst().closed;

            extension.afterAll(context());

            assertThat(openUntilAfterAll).as("the reset connection outlives beforeEach").isTrue();
            assertThat(resetters.getFirst().closed).as("afterAll closed it").isTrue();
        } finally {
            DriverManager.deregisterDriver(driver);
        }
    }

    private static void beforeEachIgnoringTheUnopenableDatabase(
            @NotNull KekropDatabaseExtension extension) {
        try {
            extension.beforeEach(context());
        } catch (RuntimeException expectedFromOpeningADatabaseOnAFakeDriver) {
            // the reset has run by now, and that is all these tests look at
        }
    }

    private static @NotNull KekropDatabaseExtension extension() {
        return KekropDatabaseExtension.builder()
                .jdbcUrlVariable(URL_VAR)
                .environment(Map.of(URL_VAR, URL)::get)
                .build();
    }

    /** A stand-in that answers only {@code getStore}, with a plain map per namespace. */
    private static @NotNull ExtensionContext context() {
        Map<ExtensionContext.Namespace, Map<Object, Object>> stores = new HashMap<>();
        return (ExtensionContext)
                Proxy.newProxyInstance(
                        KekropDatabaseExtensionResetConnectionTest.class.getClassLoader(),
                        new Class<?>[] {ExtensionContext.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("getStore")) {
                                Map<Object, Object> content =
                                        stores.computeIfAbsent(
                                                (ExtensionContext.Namespace) args[0],
                                                key -> new HashMap<>());
                                return Proxy.newProxyInstance(
                                        KekropDatabaseExtensionResetConnectionTest.class
                                                .getClassLoader(),
                                        new Class<?>[] {ExtensionContext.Store.class},
                                        (storeProxy, storeMethod, storeArgs) ->
                                                switch (storeMethod.getName()) {
                                                    case "get" -> content.get(storeArgs[0]);
                                                    case "remove" -> content.remove(storeArgs[0]);
                                                    case "put" ->
                                                            content.put(storeArgs[0], storeArgs[1]);
                                                    default ->
                                                            throw new UnsupportedOperationException(
                                                                    storeMethod.getName());
                                                });
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
    }

    /** One fake physical connection: runs statements, records resets and its own close. */
    private static final class RecordedConnection {

        private int resets;
        private boolean closed;

        private @NotNull Connection connection() {
            return (Connection)
                    Proxy.newProxyInstance(
                            KekropDatabaseExtensionResetConnectionTest.class.getClassLoader(),
                            new Class<?>[] {Connection.class},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "createStatement" -> statement();
                                        case "close" -> {
                                            closed = true;
                                            yield null;
                                        }
                                        case "isClosed" -> closed;
                                        case "isValid" -> !closed;
                                        case "hashCode" -> System.identityHashCode(proxy);
                                        case "equals" -> proxy == args[0];
                                        case "toString" -> "RecordedConnection";
                                        default ->
                                                throw new SQLException(
                                                        "the fake connection does not support "
                                                                + method.getName());
                                    });
        }

        private @NotNull Statement statement() {
            return (Statement)
                    Proxy.newProxyInstance(
                            KekropDatabaseExtensionResetConnectionTest.class.getClassLoader(),
                            new Class<?>[] {Statement.class},
                            (proxy, method, args) -> {
                                if (method.getName().equals("execute")
                                        && String.valueOf(args[0]).startsWith("DROP SCHEMA")) {
                                    resets++;
                                }
                                return switch (method.getName()) {
                                    case "execute" -> false;
                                    case "close" -> null;
                                    default ->
                                            throw new SQLException(
                                                    "the fake statement does not support "
                                                            + method.getName());
                                };
                            });
        }
    }

    /** Hands out a fresh {@link RecordedConnection} for every connect to its private URL scheme. */
    private static final class CountingDriver implements Driver {

        private final List<RecordedConnection> connections = new ArrayList<>();

        @Override
        public @Nullable Connection connect(@NotNull String url, @Nullable Properties info) {
            if (!acceptsURL(url)) {
                return null;
            }
            RecordedConnection recorded = new RecordedConnection();
            connections.add(recorded);
            return recorded.connection();
        }

        @Override
        public boolean acceptsURL(@NotNull String url) {
            return url.startsWith("jdbc:qa961reset:");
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
        public Logger getParentLogger() {
            return Logger.getGlobal();
        }
    }
}
