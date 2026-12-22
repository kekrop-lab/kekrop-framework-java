package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
 * Which connects of the fixture are retried, counted at the JDBC boundary with no database and no Docker.
 *
 * <p>A scripted fake driver answers a private URL scheme: the n-th connect of a test throws the n-th
 * scripted failure, or returns a connection that only runs statements. The first connect of a class is its
 * reset connection ({@code beforeAll}); the next is the one the per-test {@code KekropDatabase} makes
 * through its pool. That database cannot really be opened on the fake, so {@code beforeEach} throws after
 * its connect, which these tests let pass: they look only at how many connects happened.
 *
 * <p><b>The seam these tests are written against</b> (it does not exist yet): a package-private
 * {@code KekropDatabaseExtension.Builder#candidates(List<TestDatabaseProvider>)} that replaces the provider
 * list the selector chooses from, which is how a container-mode fixture is reached without Docker: a
 * {@link TestcontainersDatabaseProvider} over a fake {@code ContainerStarter}.
 */
class KekropDatabaseExtensionConnectRetryTest {

    private static final @NotNull String URL = "jdbc:qa961retry:db";
    private static final @NotNull String URL_VAR = "QA961_RETRY_URL";

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName(
            "container mode: the per-test database's connect is retried after a transport failure")
    void containerModeRetriesThePoolConnect() throws SQLException {
        ScriptedDriver driver =
                new ScriptedDriver(null, new SQLException("Connection reset", "08006"));
        DriverManager.registerDriver(driver);
        try {
            KekropDatabaseExtension extension = containerFixture();
            extension.beforeAll(context());
            try {
                beforeEachIgnoringTheUnopenableDatabase(extension);

                assertThat(driver.connects)
                        .as("reset, the failed pool connect, and its retry")
                        .isGreaterThanOrEqualTo(3);
            } finally {
                extension.afterAll(context());
            }
        } finally {
            DriverManager.deregisterDriver(driver);
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName(
            "container mode: a non-transport failure of the per-test database's connect is not retried")
    void containerModeDoesNotRetryAnAuthenticationFailure() throws SQLException {
        ScriptedDriver driver =
                new ScriptedDriver(
                        null, new SQLException("password authentication failed", "28P01"));
        DriverManager.registerDriver(driver);
        try {
            KekropDatabaseExtension extension = containerFixture();
            extension.beforeAll(context());
            try {
                RuntimeException failure = beforeEachFailure(extension);

                assertThat(driver.connects)
                        .as("reset, and the one failed pool connect")
                        .isEqualTo(2);
                List<Throwable> chain = new ArrayList<>();
                for (Throwable link = failure;
                        link != null && chain.size() < 16;
                        link = link.getCause()) {
                    chain.add(link);
                }
                assertThat(chain)
                        .as("the original SQLException reaches the caller")
                        .anyMatch(link ->
                                link instanceof SQLException sql
                                        && "28P01".equals(sql.getSQLState()));
                assertThat(chain)
                        .as("and no unchecked testkit exception stands in for it")
                        .noneMatch(link -> link instanceof KekropTestkitException);
            } finally {
                extension.afterAll(context());
            }
        } finally {
            DriverManager.deregisterDriver(driver);
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName("container mode: the class reset connection is retried after a transport failure")
    void containerModeRetriesTheResetConnect() throws SQLException {
        ScriptedDriver driver = new ScriptedDriver(new SQLException("Connection reset", "08006"));
        DriverManager.registerDriver(driver);
        try {
            KekropDatabaseExtension extension = containerFixture();

            extension.beforeAll(context());

            try {
                assertThat(driver.connects).as("one failure and its retry").isEqualTo(2);
            } finally {
                extension.afterAll(context());
            }
        } finally {
            DriverManager.deregisterDriver(driver);
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName("environment mode: the per-test database's connect is never retried")
    void environmentModeDoesNotRetryThePoolConnect() throws SQLException {
        ScriptedDriver driver =
                new ScriptedDriver(null, new SQLException("Connection reset", "08006"));
        DriverManager.registerDriver(driver);
        try {
            KekropDatabaseExtension extension = environmentFixture();
            extension.beforeAll(context());
            try {
                beforeEachIgnoringTheUnopenableDatabase(extension);

                assertThat(driver.connects)
                        .as("reset, and the one failed pool connect")
                        .isEqualTo(2);
            } finally {
                extension.afterAll(context());
            }
        } finally {
            DriverManager.deregisterDriver(driver);
        }
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName("environment mode: the class reset connection is never retried")
    void environmentModeDoesNotRetryTheResetConnect() throws SQLException {
        ScriptedDriver driver = new ScriptedDriver(new SQLException("Connection reset", "08006"));
        DriverManager.registerDriver(driver);
        try {
            KekropDatabaseExtension extension = environmentFixture();

            assertThatThrownBy(() -> extension.beforeAll(context()))
                    .isInstanceOf(KekropTestkitException.class);

            assertThat(driver.connects).isEqualTo(1);
        } finally {
            DriverManager.deregisterDriver(driver);
        }
    }

    private static @NotNull KekropDatabaseExtension containerFixture() {
        TestcontainersDatabaseProvider provider =
                new TestcontainersDatabaseProvider(
                        "postgres:18.4-alpine",
                        className -> true,
                        image ->
                                new TestcontainersDatabaseProvider.ContainerHandle() {
                                    @Override
                                    public @NotNull ConnectionSettings settings() {
                                        return new ConnectionSettings(URL, null, null);
                                    }

                                    @Override
                                    public void close() {}
                                },
                        new SharedContainers());
        return KekropDatabaseExtension.builder()
                .jdbcUrlVariable(URL_VAR)
                .environment(Map.<String, String>of()::get)
                .candidates(List.of(provider))
                .build();
    }

    private static @NotNull KekropDatabaseExtension environmentFixture() {
        return KekropDatabaseExtension.builder()
                .jdbcUrlVariable(URL_VAR)
                .environment(Map.of(URL_VAR, URL)::get)
                .build();
    }

    private static void beforeEachIgnoringTheUnopenableDatabase(
            @NotNull KekropDatabaseExtension extension) {
        try {
            extension.beforeEach(context());
        } catch (RuntimeException expectedFromOpeningADatabaseOnAFakeDriver) {
            // the failure is the point of the fake driver; the caller only wants the probe to have
            // run
        }
    }

    /** What {@code beforeEach} threw, or {@code null}: opening a database on a fake driver normally fails. */
    private static @Nullable RuntimeException beforeEachFailure(
            @NotNull KekropDatabaseExtension extension) {
        try {
            extension.beforeEach(context());
            return null;
        } catch (RuntimeException expectedFromOpeningADatabaseOnAFakeDriver) {
            return expectedFromOpeningADatabaseOnAFakeDriver;
        }
    }

    /** A stand-in that answers only {@code getStore}, with a plain map per namespace. */
    private static @NotNull ExtensionContext context() {
        Map<ExtensionContext.Namespace, Map<Object, Object>> stores = new HashMap<>();
        return (ExtensionContext)
                Proxy.newProxyInstance(
                        KekropDatabaseExtensionConnectRetryTest.class.getClassLoader(),
                        new Class<?>[] {ExtensionContext.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("getStore")) {
                                Map<Object, Object> content =
                                        stores.computeIfAbsent(
                                                (ExtensionContext.Namespace) args[0],
                                                key -> new HashMap<>());
                                return Proxy.newProxyInstance(
                                        KekropDatabaseExtensionConnectRetryTest.class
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

    private static @NotNull Connection connection() {
        return (Connection)
                Proxy.newProxyInstance(
                        KekropDatabaseExtensionConnectRetryTest.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "createStatement" -> statement();
                                    case "close" -> null;
                                    case "isClosed" -> false;
                                    case "isValid" -> true;
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "equals" -> proxy == args[0];
                                    case "toString" -> "FakeConnection";
                                    default ->
                                            throw new SQLException(
                                                    "the fake connection does not support "
                                                            + method.getName());
                                });
    }

    private static @NotNull Statement statement() {
        return (Statement)
                Proxy.newProxyInstance(
                        KekropDatabaseExtensionConnectRetryTest.class.getClassLoader(),
                        new Class<?>[] {Statement.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "execute" -> false;
                                    case "close" -> null;
                                    default ->
                                            throw new SQLException(
                                                    "the fake statement does not support "
                                                            + method.getName());
                                });
    }

    /** The n-th connect throws the n-th scripted failure ({@code null}: succeeds); later connects succeed. */
    private static final class ScriptedDriver implements Driver {

        private final @NotNull List<SQLException> script;
        private int connects;

        private ScriptedDriver(@Nullable SQLException... script) {
            this.script = java.util.Arrays.asList(script);
        }

        @Override
        public @Nullable Connection connect(@NotNull String url, @Nullable Properties info)
                throws SQLException {
            if (!acceptsURL(url)) {
                return null;
            }
            connects++;
            if (connects <= script.size() && script.get(connects - 1) != null) {
                throw script.get(connects - 1);
            }
            return connection();
        }

        @Override
        public boolean acceptsURL(@NotNull String url) {
            return url.startsWith("jdbc:qa961retry:");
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
