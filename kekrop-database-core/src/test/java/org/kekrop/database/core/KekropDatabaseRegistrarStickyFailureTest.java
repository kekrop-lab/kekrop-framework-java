package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.FakeServiceLoaderDialect;

// Pins DATABASE-CORE-REGISTRY-15.
/**
 * The sticky-failure half of the once-per-JVM registrar latch (originally
 * the discovery mechanism itself was later replaced by {@code
 * ServiceLoader}-over-{@code KekropEntityRegistrar} discovery — see {@link
 * KekropDatabaseRegistrarDiscoveryTest} for that half's own throwing-provider variant, exercised through
 * a real multi-provider {@code ServiceLoader} discovery rather than reflection): before the original
 * fix, {@code KekropDatabase.invokeGeneratedRegistrarOnce} marked its latch {@code true} BEFORE
 * attempting the registrar invocation, so a failed FIRST attempt left {@code EntityRegistry} only
 * partially populated and every SUBSEQUENT {@code open(...)} in the same JVM silently skipped
 * re-registration and proceeded straight into schema reconciliation against that incomplete registry — a
 * silent data-loss risk under the default {@code schema-drop-orphans = true} (an unregistered-but-live
 * table reads as an orphan).
 *
 * <p><b>White-box: the FIRST attempt's failure is seeded via reflection into {@code
 * KekropDatabase}'s private static {@code registrarInvoked}/{@code registrarFailure} fields</b>, rather
 * than through a real failing provider. This module's own test classpath registers no {@code
 * KekropEntityRegistrar} via {@code META-INF/services} at all ({@link KekropDatabaseRegistrarAbsentTest},
 * same module, same test classpath) — adding one here to seed a real failure would make it no longer
 * absent, contradicting {@code KekropDatabaseRegistrarAbsentTest}'s own premise on the very same
 * classpath. Seeding the post-failure STATE directly instead isolates exactly the mechanism this fix
 * changes — what a second {@code invokeGeneratedRegistrarOnce} call does once a first attempt is known
 * to have failed — without touching that fixture boundary.
 */
class KekropDatabaseRegistrarStickyFailureTest {

    private static class FakeDataSource implements DataSource {
        @Override
        public Connection getConnection() {
            throw new AssertionError(
                    "must never be reached: a sticky registrar failure must short-circuit before schema "
                            + "reconciliation ever borrows a connection");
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

    @BeforeEach
    void resetState() {
        KekropDatabase.resetRegistrarLatch();
        KekropDatabase.resetRegistry();
    }

    @AfterEach
    void resetStateAfter() {
        KekropDatabase.resetRegistrarLatch();
        KekropDatabase.resetRegistry();
    }

    @NotNull
    private static KekropDatabaseConfig configNamed(@NotNull String name) {
        return new KekropDatabaseConfig(
                "jdbc:x", null, null, null, name, "", 10, true, SchemaChangesMode.AUTO);
    }

    /** Reflectively seeds {@code KekropDatabase}'s private static latch fields into the "first attempt
     * already failed" state, as if a genuine {@code registerAll()} had thrown {@code cause}. */
    private static void seedStickyFailure(@NotNull RuntimeException cause)
            throws ReflectiveOperationException {
        setPrivateStaticField("registrarInvoked", true);
        setPrivateStaticField("registrarFailure", cause);
    }

    private static void setPrivateStaticField(@NotNull String fieldName, Object value)
            throws ReflectiveOperationException {
        Field field = KekropDatabase.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(null, value);
    }

    @Test
    @DisplayName(
            "a sticky first-attempt registrar failure fails EVERY subsequent open() with an "
                    + "addressed KekropDatabaseException pointing at the original cause, and never reaches "
                    + "schema reconciliation (the DataSource is never touched)")
    @SuppressWarnings(
            "resource") // openInternal(...) is asserted to throw, so no KekropDatabase instance
    // ever exists to close (same precedent as the openInternal tests in KekropDatabaseTest)
    void openFailsFastOnAStickyRegistrarFailureAndNeverReachesSchemaReconciliation()
            throws ReflectiveOperationException {
        KekropDatabaseException originalFailure =
                new KekropDatabaseException("registerAll() blew up (injected)");
        seedStickyFailure(originalFailure);

        assertThatThrownBy(() ->
                        KekropDatabase.openInternal(
                                new FakeDataSource(), configNamed("sticky-failure-probe"), null))
                .isInstanceOf(KekropDatabaseException.class)
                .as(
                        "the sticky failure must be addressed and must reference the original cause, not be "
                                + "silently swallowed")
                .hasCause(originalFailure);
    }

    @Test
    @DisplayName(
            "resetRegistrarLatch() clears the sticky failure too — a subsequent open() after reset "
                    + "is a normal fresh first attempt again (the absent-registrar branch on this module's "
                    + "test classpath), not a permanently-poisoned JVM")
    void resetRegistrarLatchClearsTheStickyFailure() throws ReflectiveOperationException {
        seedStickyFailure(new KekropDatabaseException("registerAll() blew up (injected)"));

        KekropDatabase.resetRegistrarLatch();

        assertThatCode(
                        () -> {
                            try (KekropDatabase database =
                                    KekropDatabase.open(
                                            new NoOpDataSource(),
                                            configNamed("sticky-reset-probe"))) {
                                assertThat(database).isNotNull();
                            }
                        })
                .as(
                        "after resetRegistrarLatch(), open() must succeed again (no generated registrar on this "
                                + "module's test classpath, and no leftover sticky failure)")
                .doesNotThrowAnyException();
    }

    /** A working (no-op) {@link DataSource}, used only by the reset-recovery test above, once the sticky
     * failure is expected to be gone and schema reconciliation is legitimately reached again. */
    private static class NoOpDataSource implements DataSource {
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

    /** {@code getMetaData} is handled explicitly — see {@code
     * KekropDatabaseTest}'s own {@code noOpConnection} for why: {@link FakeServiceLoaderDialect}'s
     * {@code supportedServerMajorVersion} is abstract with no opt-out, so this connection must answer
     * {@code getMetaData} with a matching major version or the open-time guard NPEs. */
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
}
