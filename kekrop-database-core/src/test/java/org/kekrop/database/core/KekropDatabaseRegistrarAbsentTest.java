package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.FakeServiceLoaderDialect;

// Pins DATABASE-CORE-REGISTRY-14.
/**
 * The "zero providers discovered" half of fix (see {@link
 * KekropDatabaseRegistrarDiscoveryTest} for the multi-provider/duplicate-name/sticky-failure halves, and
 * {@link KekropDatabaseRegistrarStickyFailureTest} for the sticky-failure latch mechanics): {@code
 * KekropDatabase.open(...)} discovers every {@link org.kekrop.database.core.metadata.KekropEntityRegistrar}
 * provider via {@link java.util.ServiceLoader} and must tolerate discovering NONE — a raw-lane-only app
 * (no {@code @Table} entity ever processed) is a legitimate configuration. Superseded the earlier
 * fixed-name {@code Class.forName("org.kekrop.database.generated.KekropRegistrar")} lookup and its own
 * {@code ClassNotFoundException}-tolerance branch.
 * <p>
 * This module's own test classpath carries NO {@code META-INF/services} registration for {@code
 * KekropEntityRegistrar} (unlike {@code kekrop-database-handler}'s test classpath, which deliberately
 * adds a hand-written stand-in for the OLD fixed-name mechanism — see that module's own companion test's
 * Javadoc), so this is the genuine zero-providers case the contract must tolerate, exercised through the
 * same {@code FakeServiceLoaderDialect}-backed {@code open(dataSource, cfg)} path {@code
 * KekropDatabaseTest} already uses.
 * <p>
 * {@code KekropDatabase}'s registrar once-per-JVM latch is a static, process-wide field with no reset hook
 * of its own until now — {@link KekropDatabase#resetRegistrarLatch resetRegistrarLatch}
 * is called in {@link #resetRegistrarLatch} below so this test's zero-providers branch runs
 * regardless of which other test class in this module happened to call {@code open(...)} first and consume
 * the latch; without it, this oracle held only by accident of surefire's file-ordering (this class sorts
 * before {@code KekropDatabaseTest}).
 */
class KekropDatabaseRegistrarAbsentTest {

    /** Mirrors {@code KekropDatabaseTest}'s own {@code FakeDataSource}: a working (no-op) connection is
     * required since {@code open(...)} unconditionally reconciles schema. */
    private static class FakeDataSource implements DataSource {
        @Override
        public Connection getConnection() {
            return noOpConnection();
        }

        @Override
        public Connection getConnection(String username, String password) {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.io.PrintWriter getLogWriter() {
            return null;
        }

        @Override
        public void setLogWriter(java.io.PrintWriter out) {}

        @Override
        public void setLoginTimeout(int seconds) {}

        @Override
        public int getLoginTimeout() {
            return 0;
        }

        @Override
        public java.util.logging.Logger getParentLogger() {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> T unwrap(Class<T> iface) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return false;
        }
    }

    /** {@code getMetaData} is handled explicitly: {@link
     * FakeServiceLoaderDialect} — this test's own auto-selected dialect — unconditionally declares
     * {@link FakeServiceLoaderDialect#FAKE_MAJOR_VERSION}, since the guard's {@code
     * supportedServerMajorVersion} is abstract with no opt-out; leaving {@code getMetaData} unhandled
     * would NPE inside {@code KekropDatabase}'s open-time guard (precedent: {@code KekropDatabaseTest}'s
     * own {@code noOpConnection}). */
    @NotNull
    private static Connection noOpConnection() {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) -> {
                            String name = method.getName();
                            if ("equals".equals(name) && args != null && args.length == 1) {
                                return proxy == args[0];
                            }
                            if ("hashCode".equals(name) && (args == null || args.length == 0)) {
                                return System.identityHashCode(proxy);
                            }
                            if ("toString".equals(name) && (args == null || args.length == 0)) {
                                return "noOpConnection";
                            }
                            if ("getMetaData".equals(name)) {
                                return metadataReportingFakeMajorVersion();
                            }
                            return method.getReturnType() == boolean.class ? true : null;
                        });
    }

    @NotNull
    private static DatabaseMetaData metadataReportingFakeMajorVersion() {
        return (DatabaseMetaData)
                Proxy.newProxyInstance(
                        DatabaseMetaData.class.getClassLoader(),
                        new Class<?>[] {DatabaseMetaData.class},
                        (proxy, method, args) -> {
                            String name = method.getName();
                            if ("getDatabaseMajorVersion".equals(name)) {
                                return FakeServiceLoaderDialect.FAKE_MAJOR_VERSION;
                            }
                            if ("equals".equals(name) && args != null && args.length == 1) {
                                return proxy == args[0];
                            }
                            if ("hashCode".equals(name) && (args == null || args.length == 0)) {
                                return System.identityHashCode(proxy);
                            }
                            if ("toString".equals(name) && (args == null || args.length == 0)) {
                                return "noOpMetaData";
                            }
                            return method.getReturnType() == boolean.class ? true : null;
                        });
    }

    @BeforeEach
    void resetRegistrarLatch() {
        KekropDatabase.resetRegistrarLatch();
    }

    @AfterEach
    void resetRegistry() {
        KekropDatabase.resetRegistry();
    }

    @Test
    @DisplayName(
            "open() tolerates zero KekropEntityRegistrar providers discovered via ServiceLoader — "
                    + "a raw-lane-only app is legitimate")
    void openToleratesAnAbsentRegistrar() {
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:x",
                        null,
                        null,
                        null,
                        "registrar-absent-probe",
                        "",
                        10,
                        true,
                        SchemaChangesMode.AUTO);

        assertThatCode(
                        () -> {
                            try (KekropDatabase database =
                                    KekropDatabase.open(new FakeDataSource(), config)) {
                                assertThat(database).isNotNull();
                            }
                        })
                .as("zero discovered KekropEntityRegistrar providers must never fail open()")
                .doesNotThrowAnyException();
    }
}
