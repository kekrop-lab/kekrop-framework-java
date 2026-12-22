package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Properties;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.FakeServiceLoaderDialect;
import org.kekrop.metrics.KekropMetrics;

/**
 * Pins DATABASE-CORE-METRICS-3 (a pool built by {@code open(KekropDatabaseConfig)} is tagged with the
 * database's registry name) and the injected-DataSource half of DATABASE-CORE-METRICS-2 (an application's own
 * DataSource gets no core pool metrics).
 */
@DisplayName("KekropDatabase pool metrics tagging")
class KekropDatabasePoolMetricsTest {

    private static final String URL_PREFIX = "jdbc:kekrop-pool-metrics-driver:";

    private static final Driver DRIVER =
            new Driver() {
                @Override
                public @Nullable Connection connect(String url, Properties info) {
                    return acceptsURL(url) ? connection() : null;
                }

                @Override
                public boolean acceptsURL(String url) {
                    return url != null && url.startsWith(URL_PREFIX);
                }

                @Override
                public DriverPropertyInfo @NotNull [] getPropertyInfo(String url, Properties info) {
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
                public @NotNull Logger getParentLogger() throws SQLFeatureNotSupportedException {
                    throw new SQLFeatureNotSupportedException();
                }
            };

    @BeforeAll
    static void registerDriver() throws SQLException {
        DriverManager.registerDriver(DRIVER);
    }

    @AfterAll
    static void deregisterDriver() throws SQLException {
        DriverManager.deregisterDriver(DRIVER);
    }

    @AfterEach
    void resetRegistry() {
        KekropDatabase.resetRegistry();
    }

    private static @NotNull Connection connection() {
        DatabaseMetaData metaData =
                (DatabaseMetaData)
                        Proxy.newProxyInstance(
                                DatabaseMetaData.class.getClassLoader(),
                                new Class<?>[] {DatabaseMetaData.class},
                                (proxy, method, args) ->
                                        "getDatabaseMajorVersion".equals(method.getName())
                                                ? (Object)
                                                        FakeServiceLoaderDialect.FAKE_MAJOR_VERSION
                                                : defaultValue(method.getReturnType()));
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getMetaData" -> metaData;
                                    case "isValid" -> true;
                                    case "equals" -> proxy == args[0];
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    default -> defaultValue(method.getReturnType());
                                });
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive() || type == void.class) {
            return null;
        }
        return type == boolean.class ? false : 0;
    }

    private static @NotNull KekropDatabaseConfig config(@NotNull String name, int poolSize) {
        return new KekropDatabaseConfig(
                URL_PREFIX + name,
                null,
                null,
                null,
                name,
                "",
                poolSize,
                true,
                SchemaChangesMode.AUTO);
    }

    @Test
    @DisplayName("open(config) builds a core pool whose metrics carry pool=<config.name()>")
    void openWithConfigTagsTheOwnedPoolWithTheDatabaseName() {
        String name = "pool-tag-" + System.nanoTime();

        KekropDatabase database = KekropDatabase.open(config(name, 3));

        assertThat(KekropMetrics.scrape())
                .contains("db_pool_connections_max{pool=\"" + name + "\"} 3.0");
        database.close();
    }

    @Test
    @DisplayName(
            "open(dataSource, config) with an injected DataSource registers no core pool metrics for "
                    + "that database")
    void openWithAnInjectedDataSourceRegistersNoPoolMetrics() {
        String name = "injected-" + System.nanoTime();
        DataSource dataSource =
                (DataSource)
                        Proxy.newProxyInstance(
                                DataSource.class.getClassLoader(),
                                new Class<?>[] {DataSource.class},
                                (proxy, method, args) ->
                                        "getConnection".equals(method.getName())
                                                ? connection()
                                                : defaultValue(method.getReturnType()));

        KekropDatabase database = KekropDatabase.open(dataSource, config(name, 3));

        assertThat(KekropMetrics.scrape()).doesNotContain("pool=\"" + name + "\"");
        database.close();
    }
}
