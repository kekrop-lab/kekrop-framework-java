package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Enumeration;
import java.util.List;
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
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.FakeServiceLoaderDialect;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-DATABASE-2, DATABASE-CORE-DATABASE-3, DATABASE-CORE-DATABASE-4,
// DATABASE-CORE-DATABASE-6,
// DATABASE-CORE-DATABASE-7, DATABASE-CORE-DATABASE-8, DATABASE-CORE-DATABASE-9,
// DATABASE-CORE-OPEN-1, DATABASE-CORE-OPEN-2.
/**
 * Bucket-A contract oracle for {@link KekropDatabase}, pinning the contract:
 * open/register, {@code get(name)}/{@code get} default-database resolution, close/deregister, and the
 * dialect wiring. Exercised through {@link KekropDatabase#open(DataSource, KekropDatabaseConfig)}
 * — the {@link org.kekrop.database.core.connection.ConnectionPool}-backed {@code open(cfg)} overload needs
 * a real JDBC driver only for the two tests that build one directly ({@link
 * #openWithConfigOwnsItsPoolAndCloseClosesIt}, {@link #openWithInjectedPoolDoesNotOwnItAndCloseLeavesItOpen})
 * — see {@link FakeJdbcDriver}.
 *
 * <p><b>{@code open(...)} now unconditionally reconciles the schema</b> on a connection
 * borrowed from the {@link DataSource}, before registering the database — every {@code open(...)} call
 * in this suite therefore needs a working connection, not just the tests that exercise one on purpose.
 * {@link FakeServiceLoaderDialect} (the sole {@code ServiceLoader}-discovered dialect on this module's
 * test classpath, hence auto-selected everywhere below) answers {@code introspect}/{@code ddl} as quiet
 * no-ops (see its own Javadoc), so reconciliation is a real but silent no-op throughout this suite.
 *
 * <p>Every test resets the static registry in {@link #resetRegistry} — it is process-wide state,
 * so leaving a registration behind would leak into the next test (precedent: {@code EntityRegistryTest}).
 */
@DisplayName("KekropDatabase contract")
class KekropDatabaseTest {

    /**
     * A hand-rolled {@code java.sql.Driver} test double, registered ({@link #registerFakeJdbcDriver}) /
     * deregistered ({@link #deregisterFakeJdbcDriver}) for the whole suite: {@link
     * #openWithConfigOwnsItsPoolAndCloseClosesIt} and {@link
     * #openWithInjectedPoolDoesNotOwnItAndCloseLeavesItOpen} each build a real {@link
     * org.kekrop.database.core.connection.ConnectionPool} via its public, {@link DriverManager}-backed
     * constructor, pointed at a URL with genuinely no driver registered — the pre-trick that let
     * {@code open(...)} succeed without ever actually connecting. Since {@code open(...)}
     * unconditionally borrows one connection for schema reconciliation before the database becomes
     * usable, that trick no longer works: a URL with no driver at all now fails {@code open(...)} itself
     * before either test can even reach the pool-ownership behavior it means to exercise. This driver
     * accepts exactly {@value #URL_PREFIX}-prefixed URLs and hands back {@link #noOpConnection} —
     * {@code kekrop-database-core} still never depends on a *real* JDBC driver; this is a same-JVM
     * test double registered via the standard {@link DriverManager} SPI, not an added dependency.
     */
    private static final class FakeJdbcDriver implements Driver {
        static final String URL_PREFIX = "jdbc:kekrop-fake-driver:";

        @Override
        public @Nullable Connection connect(String url, Properties info) {
            return acceptsURL(url) ? noOpConnection() : null;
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
            throw new SQLFeatureNotSupportedException(
                    "FakeJdbcDriver does not use java.util.logging.");
        }
    }

    @BeforeAll
    static void registerFakeJdbcDriver() throws SQLException {
        DriverManager.registerDriver(new FakeJdbcDriver());
    }

    @AfterAll
    static void deregisterFakeJdbcDriver() throws SQLException {
        Enumeration<Driver> drivers = DriverManager.getDrivers();
        while (drivers.hasMoreElements()) {
            Driver driver = drivers.nextElement();
            if (driver instanceof FakeJdbcDriver) {
                DriverManager.deregisterDriver(driver);
            }
        }
    }

    /**
     * A minimal, non-{@link org.kekrop.database.core.connection.ConnectionPool} {@link DataSource}.
     * Declares {@code throws SQLException} (matching {@link DataSource#getConnection()} exactly, even
     * though this base implementation never actually throws it) so a subclass overriding it — e.g.
     * {@link #openPropagatesSchemaReconciliationConnectionFailureAndDoesNotRegister()}'s failing probe
     * — remains free to declare it too: once an override narrows a {@code throws} clause, the JLS binds
     * every further override to that narrower signature, not back to the original interface.
     */
    private static class FakeDataSource implements DataSource {
        @Override
        public Connection getConnection() throws SQLException {
            // Open(...) unconditionally borrows a connection for schema reconciliation, so
            // every default-shaped FakeDataSource in this suite needs a working (if inert)
            // connection —
            // see the class Javadoc.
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

    private static @NotNull KekropDatabaseConfig configNamed(@NotNull String name) {
        return new KekropDatabaseConfig(
                "jdbc:x", null, null, null, name, "", 10, true, SchemaChangesMode.AUTO);
    }

    /**
     * Adversarial coverage: a probe entity solely for {@link #tableWiresControllerThroughToTheResolvedDialect}
     * — {@code table(Class)} had no other test coverage. Registered once via {@link
     * #registerTableWiringProbeEntity}; cleared, along with every other entity this class registers,
     * once this whole test class has run, by {@link org.kekrop.database.core.metadata.EntityRegistryResetExtension},
     * auto-registered module-wide via JUnit 5 extension autodetection ({@code
     * junit-platform.properties}) rather than an opt-in per-class annotation — {@link EntityRegistry} is
     * process-wide state that would otherwise leak into whichever test class the JVM happens to run next.
     */
    private static final class TableWiringProbeEntity implements KekropEntity {}

    @BeforeAll
    static void registerTableWiringProbeEntity() {
        EntityRegistry.register(
                TableWiringProbeEntity.class,
                new TableMeta("probe", SchemaMode.MANAGED, List.of(), List.of()));
    }

    @AfterEach
    void resetRegistry() {
        KekropDatabase.resetRegistry();
    }

    @Test
    @DisplayName(
            "open(dataSource, cfg) registers the database under cfg.name() and resolves the dialect")
    void openRegistersDatabaseAndResolvesDialect() {
        KekropDatabase database = KekropDatabase.open(new FakeDataSource(), configNamed("primary"));

        assertThat(KekropDatabase.get("primary")).isSameAs(database);
        assertThat(database.dialect()).isInstanceOf(FakeServiceLoaderDialect.class);
        assertThat(database.config().name()).isEqualTo("primary");
    }

    @Test
    @DisplayName(
            "open(dataSource, cfg) fails fast on open when the configured dialect is unknown, and "
                    + "leaves no half-open registration behind")
    void openFailsFastOnUnknownDialectAndDoesNotRegister() {
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:x",
                        null,
                        null,
                        "no-such-dialect",
                        "primary",
                        "",
                        10,
                        true,
                        SchemaChangesMode.AUTO);

        assertThatThrownBy(
                        () -> {
                            try (KekropDatabase neverReached =
                                    KekropDatabase.open(new FakeDataSource(), config)) {
                                // never reached: DialectResolver.resolve(...) throws before
                                // open(...) returns
                                assertThat(neverReached).isNotNull();
                            }
                        })
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("no-such-dialect");

        // DialectResolver.resolve(...) runs before REGISTRY.putIfAbsent(...) in open(...); this
        // pins that
        // ordering — a half-open registration under "primary" would otherwise silently survive the
        // failed open.
        assertThatThrownBy(() -> KekropDatabase.get("primary"))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "open(dataSource, cfg) fails fast when schema reconciliation cannot even obtain a "
                    + "connection, and leaves no half-open registration behind")
    void openPropagatesSchemaReconciliationConnectionFailureAndDoesNotRegister() {
        // A dedicated wiring probe for the diff/plan matrix itself is SchemaReconcilerTest's
        // job (via the package-private test seam); this only pins that a reconciliation-stage
        // failure
        // reaches the caller of open(...) as an addressed KekropDatabaseException, exactly like the
        // dialect-resolution failure above, and that it happens before the database is registered.
        FakeDataSource failingConnection =
                new FakeDataSource() {
                    @Override
                    public Connection getConnection() throws SQLException {
                        throw new SQLException("simulated connection failure");
                    }
                };

        assertThatThrownBy(
                        () -> {
                            try (KekropDatabase neverReached =
                                    KekropDatabase.open(
                                            failingConnection, configNamed("primary"))) {
                                // never reached: reconcileSchema(...) throws before open(...)
                                // returns
                                assertThat(neverReached).isNotNull();
                            }
                        })
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("schema reconciliation")
                .hasCauseInstanceOf(SQLException.class);

        assertThatThrownBy(() -> KekropDatabase.get("primary"))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName("open(dataSource, cfg) fails fast when a database is already open under that name")
    void openFailsFastOnDuplicateName() {
        try (KekropDatabase first =
                KekropDatabase.open(new FakeDataSource(), configNamed("primary"))) {
            assertThat(first).isNotNull();

            assertThatThrownBy(
                            () -> {
                                try (KekropDatabase neverReached =
                                        KekropDatabase.open(
                                                new FakeDataSource(), configNamed("primary"))) {
                                    // never reached: open(...) throws before returning, "primary"
                                    // is already registered
                                    assertThat(neverReached).isNotNull();
                                }
                            })
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("primary");
        }
    }

    // --- open(...) null-safety ------------------------------------------
    // Every open(...) failure scenario above drives a real (fake) DataSource/config through — none
    // of
    // them exercised the three Objects.requireNonNull guards across the two public overloads
    // themselves,
    // which had no test anywhere in the suite.

    @Test
    @DisplayName("open(cfg) rejects a null config")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void openWithConfigOnlyRejectsNullConfig() {
        assertThatThrownBy(
                        () -> {
                            try (KekropDatabase neverReached = KekropDatabase.open(null)) {
                                // never reached: open(...) throws before returning
                                assertThat(neverReached).isNotNull();
                            }
                        })
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("config");
    }

    @Test
    @DisplayName("open(dataSource, cfg) rejects a null dataSource")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void openWithDataSourceRejectsNullDataSource() {
        assertThatThrownBy(
                        () -> {
                            try (KekropDatabase neverReached =
                                    KekropDatabase.open(null, configNamed("primary"))) {
                                // never reached: open(...) throws before returning
                                assertThat(neverReached).isNotNull();
                            }
                        })
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("dataSource");
    }

    @Test
    @DisplayName("open(dataSource, cfg) rejects a null cfg")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void openWithDataSourceRejectsNullConfig() {
        assertThatThrownBy(
                        () -> {
                            try (KekropDatabase neverReached =
                                    KekropDatabase.open(new FakeDataSource(), null)) {
                                // never reached: open(...) throws before returning
                                assertThat(neverReached).isNotNull();
                            }
                        })
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("config");
    }

    @Test
    @DisplayName("get(name) fails fast, never an NPE, when no database is open under that name")
    void getByNameFailsFastWhenNotOpen() {
        assertThatThrownBy(() -> KekropDatabase.get("nope"))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("nope");
    }

    @Test
    @DisplayName("get() resolves the database registered under the default name")
    void getResolvesDefaultNamedDatabase() {
        KekropDatabase database =
                KekropDatabase.open(
                        new FakeDataSource(), configNamed(KekropDatabaseConfig.DEFAULT_NAME));

        assertThat(KekropDatabase.get()).isSameAs(database);
    }

    @Test
    @DisplayName("get() falls back to the sole open database when none is named default")
    void getFallsBackToSoleOpenDatabase() {
        KekropDatabase database = KekropDatabase.open(new FakeDataSource(), configNamed("only"));

        assertThat(KekropDatabase.get()).isSameAs(database);
    }

    @Test
    @DisplayName("get() fails fast when several databases are open and none is named default")
    void getFailsFastWhenAmbiguous() {
        try (KekropDatabase first =
                        KekropDatabase.open(new FakeDataSource(), configNamed("first"));
                KekropDatabase second =
                        KekropDatabase.open(new FakeDataSource(), configNamed("second"))) {
            assertThat(first).isNotNull();
            assertThat(second).isNotNull();

            assertThatThrownBy(KekropDatabase::get)
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("first")
                    .hasMessageContaining("second");
        }
    }

    @Test
    @DisplayName("get() fails fast when no database is open")
    void getFailsFastWhenNoneOpen() {
        assertThatThrownBy(KekropDatabase::get).isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName("close() deregisters the database, and is idempotent")
    void closeDeregistersAndIsIdempotent() {
        KekropDatabase database = KekropDatabase.open(new FakeDataSource(), configNamed("primary"));

        database.close();
        assertThatThrownBy(() -> KekropDatabase.get("primary"))
                .isInstanceOf(KekropDatabaseException.class);

        database.close(); // no-op, does not throw
    }

    @Test
    @DisplayName(
            "closing one database does not deregister a different one opened under the same name "
                    + "later")
    void closeOnlyRemovesTheExactRegisteredInstance() {
        KekropDatabase first = KekropDatabase.open(new FakeDataSource(), configNamed("primary"));
        first.close();
        KekropDatabase second = KekropDatabase.open(new FakeDataSource(), configNamed("primary"));

        first.close(); // stale handle: must not evict the new registration

        assertThat(KekropDatabase.get("primary")).isSameAs(second);
    }

    /**
     * A no-op {@link Connection}: every call returns Java's default value and never throws. {@code
     * equals}/{@code hashCode} are handled explicitly on the proxy itself — delegating them to {@code
     * method.getReturnType == boolean.class ? true : null} returns a boxed {@code null} for {@code
     * hashCode} (return type {@code int}), which the {@link java.lang.reflect.Proxy} dispatch mechanism
     * cannot unbox and would throw an NPE.
     *
     * <p>{@code getMetaData} is handled explicitly too: {@link
     * FakeServiceLoaderDialect} — the sole {@code ServiceLoader}-discovered dialect throughout this suite —
     * now unconditionally declares {@link FakeServiceLoaderDialect#FAKE_MAJOR_VERSION}, since the guard's
     * {@link org.kekrop.database.core.dialect.Dialect#supportedServerMajorVersion} is abstract with no
     * opt-out; leaving {@code getMetaData} on the generic {@code null}-for-non-boolean default would NPE
     * inside {@code KekropDatabase}'s open-time guard before ever reaching this connection's other calls.
     */
    private static @NotNull Connection noOpConnection() {
        return (Connection)
                java.lang.reflect.Proxy.newProxyInstance(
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

    /** A {@link DatabaseMetaData} test double reporting {@link FakeServiceLoaderDialect#FAKE_MAJOR_VERSION}
     * from {@code getDatabaseMajorVersion()} — the counterpart {@link #noOpConnection()}'s {@code
     * getMetaData()} hands back, so this suite's open-time version guard sees a matching major version
     * (precedent: {@code KekropDatabaseVersionGuardTest}'s own {@code Connection}/{@code DatabaseMetaData}
     * proxy pair). */
    @NotNull
    private static DatabaseMetaData metadataReportingFakeMajorVersion() {
        return (DatabaseMetaData)
                java.lang.reflect.Proxy.newProxyInstance(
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

    @Test
    @DisplayName(
            "transaction()/withConnection() delegate to the database's own connection machinery")
    void transactionAndWithConnectionDelegate() {
        try (KekropDatabase database =
                KekropDatabase.open(
                        new FakeDataSource() {
                            @Override
                            public Connection getConnection() {
                                return noOpConnection();
                            }
                        },
                        configNamed("primary"))) {
            Integer result = database.transaction(() -> database.withConnection(connection -> 7));

            assertThat(result).isEqualTo(7);
        }
    }

    // --- transaction/withConnection null-safety ---------------------
    // The delegation test above drives real work/actions through; none of the three overloads' own
    // null-argument fail-fasts (delegating straight to TransactionContext) had a test at this
    // (KekropDatabase-facing) entry point.

    @Test
    @DisplayName("transaction(Supplier) rejects a null work")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void transactionSupplierRejectsNullWork() {
        try (KekropDatabase database =
                KekropDatabase.open(
                        new FakeDataSource() {
                            @Override
                            public Connection getConnection() {
                                return noOpConnection();
                            }
                        },
                        configNamed("primary"))) {
            assertThatThrownBy(() ->
                            database.<Void>transaction((java.util.function.Supplier<Void>) null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("work");
        }
    }

    @Test
    @DisplayName("transaction(Runnable) rejects a null work")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void transactionRunnableRejectsNullWork() {
        try (KekropDatabase database =
                KekropDatabase.open(
                        new FakeDataSource() {
                            @Override
                            public Connection getConnection() {
                                return noOpConnection();
                            }
                        },
                        configNamed("primary"))) {
            assertThatThrownBy(() -> database.transaction((Runnable) null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("work");
        }
    }

    @Test
    @DisplayName("withConnection() rejects a null action")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void withConnectionRejectsNullAction() {
        try (KekropDatabase database =
                KekropDatabase.open(
                        new FakeDataSource() {
                            @Override
                            public Connection getConnection() {
                                return noOpConnection();
                            }
                        },
                        configNamed("primary"))) {
            assertThatThrownBy(() -> database.withConnection(null))
                    .isInstanceOf(NullPointerException.class)
                    .hasMessageContaining("action");
        }
    }

    @Test
    @DisplayName(
            "open(cfg) owns its core-built pool: close() actually closes the pool, not merely "
                    + "deregisters the database")
    void openWithConfigOwnsItsPoolAndCloseClosesIt() {
        // FakeJdbcDriver.URL_PREFIX (class Javadoc): open(cfg) now needs a working connection up
        // front
        // for schema reconciliation, so the pool this test builds must actually be able to
        // connect — a "no driver at all" URL would fail open(cfg) itself, before ever reaching
        // close().
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        FakeJdbcDriver.URL_PREFIX + "owned-pool-test",
                        null,
                        null,
                        null,
                        "owned",
                        "",
                        1,
                        true,
                        SchemaChangesMode.AUTO);
        KekropDatabase database = KekropDatabase.open(config);

        database.close();

        // withConnection() still routes through the (now stale, but not-yet-garbage-collected)
        // reference
        // to the core-owned pool even after deregistration — proof close() actually closed the pool
        // (ownsDataSource == true), not merely removed the registry entry. The pool
        // itself refuses any further borrow the instant it is closed (its own "closed" check runs
        // before
        // ever touching FakeJdbcDriver again), so this assertion holds independent of the fake
        // driver.
        assertThatThrownBy(() -> database.withConnection(connection -> null))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("closed");
    }

    @Test
    @DisplayName(
            "open(dataSource, cfg) never owns the injected DataSource: close() leaves a manually "
                    + "assembled ConnectionPool open rather than short-circuiting it as closed")
    void openWithInjectedPoolDoesNotOwnItAndCloseLeavesItOpen() {
        // Built via the public, DriverManager-backed constructor so this test needs no
        // cross-package
        // access to ConnectionPool's package-private test seam (no real JDBC driver in this module)
        // —
        // FakeJdbcDriver (class Javadoc) stands in for a real one. open(dataSource, cfg) now needs
        // a
        // working connection up front for schema reconciliation, so — unlike before —
        // this pool must actually be able to connect for open(...) to succeed at all.
        org.kekrop.database.core.connection.ConnectionPool injectedPool =
                new org.kekrop.database.core.connection.ConnectionPool(
                        FakeJdbcDriver.URL_PREFIX + "test", null, null, 1);
        KekropDatabase database = KekropDatabase.open(injectedPool, configNamed("injected"));

        database.close();

        // Proof the pool was left open, as injected-DataSource ownership requires:
        // if close() had wrongly closed the injected pool (the pre-fix instanceof check),
        // getConnection()
        // would fail fast with ConnectionPool's own "pool is closed" KekropDatabaseException
        // instead of
        // succeeding here (FakeJdbcDriver always connects successfully, unlike the pre-"no driver
        // registered" setup this test used to rely on for its failure signal).
        assertThatCode(injectedPool::getConnection).doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "open(cfg) closes its owned pool when schema reconciliation cannot obtain a connection, "
                    + "instead of leaking the physical connection it may have lazily opened")
    @SuppressWarnings(
            "resource") // openInternal(...) is asserted to throw, so no KekropDatabase instance
    // ever exists to close (qodana pipeline)
    void openInternalClosesOwnedPoolWhenReconciliationConnectionFails() {
        // openInternal(...) is package-private specifically as a test seam here (its own Javadoc):
        // the
        // public open(cfg) never exposes the ConnectionPool it builds internally, so there would
        // otherwise be no way to observe whether a failed open actually closed it. Building the
        // pool
        // ourselves via the public ConnectionPool constructor and threading the exact same instance
        // through as both dataSource and ownedPool mirrors exactly what open(cfg) does internally.
        KekropDatabaseConfig config = configNamed("leak-test");
        org.kekrop.database.core.connection.ConnectionPool pool =
                new org.kekrop.database.core.connection.ConnectionPool(
                        config.url(), config.user(), config.password(), config.poolSize());

        // "jdbc:x" has no registered driver on this module's test classpath (no real JDBC driver),
        // so borrowing a connection for schema reconciliation fails — exactly the failure this test
        // means to trigger, without needing a dialect that deliberately throws.
        assertThatThrownBy(() -> KekropDatabase.openInternal(pool, config, pool))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("schema reconciliation");

        // Proof the owned pool was closed rather than leaked (precedent:
        // openWithConfigOwnsItsPoolAndCloseClosesIt):
        // a closed ConnectionPool refuses any further borrow with its own "pool is closed"
        // exception.
        assertThatThrownBy(pool::getConnection)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("closed");

        assertThatThrownBy(() -> KekropDatabase.get("leak-test"))
                .isInstanceOf(KekropDatabaseException.class);
    }

    // --- table(Class) — adversarial coverage ----------------------------

    @Test
    @DisplayName("table(entityClass) rejects a null entityClass")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void tableRejectsNullEntityClass() {
        try (KekropDatabase database =
                KekropDatabase.open(new FakeDataSource(), configNamed("primary"))) {
            assertThatThrownBy(() -> database.table(null)).isInstanceOf(NullPointerException.class);
        }
    }

    @Test
    @DisplayName(
            "table(entityClass) wires a KekropTableController whose count() genuinely reaches this "
                    + "database's own resolved Dialect through its shared CrudExecutor — not a stub returning an "
                    + "empty/constant result")
    void tableWiresControllerThroughToTheResolvedDialect() {
        try (KekropDatabase database =
                KekropDatabase.open(new FakeDataSource(), configNamed("primary"))) {
            KekropTableController<TableWiringProbeEntity> controller =
                    database.table(TableWiringProbeEntity.class);

            // FakeServiceLoaderDialect.countSql() throws UnsupportedOperationException
            // unconditionally
            // (DialectResolverTest/KekropDatabaseTest precedent: it covers name-based dialect
            // selection
            // only, never DML generation) — its propagation here, un-wrapped, all the way from
            // TableController.count() through CrudExecutor.count() into the database's own resolved
            // Dialect instance, is the proof that table(...) is genuinely wired end to end, not a
            // stub.
            assertThatThrownBy(controller::count)
                    .isInstanceOf(UnsupportedOperationException.class)
                    .hasMessageContaining("covers name-based selection only");
        }
    }

    // --- query/queryAs/execute — the raw lane wiring ------------------------

    @Test
    @DisplayName(
            "query()/execute() delegate to this database's own RawExecutor — reach the connection "
                    + "layer with the exact SQL text, not a stub returning an empty/constant result")
    void rawLaneQueryAndExecuteDelegateToRawExecutor() {
        try (KekropDatabase database =
                KekropDatabase.open(
                        new FakeDataSource() {
                            @Override
                            public Connection getConnection() {
                                return (Connection)
                                        java.lang.reflect.Proxy.newProxyInstance(
                                                Connection.class.getClassLoader(),
                                                new Class<?>[] {Connection.class},
                                                (proxy, method, args) ->
                                                        switch (method.getName()) {
                                                            case "prepareStatement" ->
                                                                    throw new java.sql.SQLException(
                                                                            "wiring-probe: "
                                                                                    + args[0]);
                                                            case "equals" -> proxy == args[0];
                                                            case "hashCode" ->
                                                                    System.identityHashCode(proxy);
                                                            // "toString" is handled explicitly (a
                                                            // String literal, not the boolean-typed
                                                            // default arm below) — without this,
                                                            // the default arm's `true : null`
                                                            // ternary
                                                            // is typed Boolean, which Proxy would
                                                            // reject at runtime should this
                                                            // method's
                                                            // toString() ever actually be invoked,
                                                            // and which Qodana's
                                                            // SuspiciousInvocationHandlerImplementation flags even though it never is here.
                                                            case "toString" ->
                                                                    "FakeConnection[wiring-probe]";
                                                            // Same reason as noOpConnection's own
                                                            // getMetaData handling above —
                                                            // the open-time version guard runs
                                                            // before this probe's
                                                            // prepareStatement() is
                                                            // ever reached, and would NPE on the
                                                            // generic null-for-non-boolean default.
                                                            case "getMetaData" ->
                                                                    metadataReportingFakeMajorVersion();
                                                            default ->
                                                                    method.getReturnType()
                                                                                    == boolean.class
                                                                            ? true
                                                                            : null;
                                                        });
                            }
                        },
                        configNamed("primary"))) {
            assertThatThrownBy(() -> database.execute("UPDATE probe SET x = ? WHERE id = ?", 1, 2L))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("UPDATE probe SET x = ? WHERE id = ?");

            assertThatThrownBy(() -> database.query("SELECT * FROM probe"))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("SELECT * FROM probe");
        }
    }

    @Test
    @DisplayName(
            "queryAs() delegates to this database's own RawExecutor, reaching the real "
                    + "EntityRegistry — not a stub — for an entity with no registered EntityAccess")
    void rawLaneQueryAsDelegatesToRawExecutor() {
        try (KekropDatabase database =
                KekropDatabase.open(new FakeDataSource(), configNamed("primary"))) {
            // TableWiringProbeEntity is registered with a TableMeta only
            // (registerTableWiringProbeEntity()
            // above), never an EntityAccess — accessOf(...) fails fast before any connection is
            // touched,
            // proof queryAs(...) genuinely reaches EntityRegistry through RawExecutor.
            assertThatThrownBy(() ->
                            database.queryAs(TableWiringProbeEntity.class, "SELECT * FROM probe"))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("no EntityAccess registered");
        }
    }

    // --- query/queryAs/execute — adversarial coverage: the varargs-null corner ----

    @Test
    @DisplayName(
            "query(sql, (Object[]) null) — passing the varargs array itself as null, not an empty "
                    + "array — fails fast with an NPE, never silently treated as zero parameters")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void queryRejectsNullVarargsArrayItself() {
        try (KekropDatabase database =
                KekropDatabase.open(new FakeDataSource(), configNamed("primary"))) {
            assertThatThrownBy(() -> database.query("SELECT 1", (Object[]) null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Test
    @DisplayName(
            "execute(sql, (Object[]) null) — same varargs-null corner as query() — fails fast with "
                    + "an NPE")
    @SuppressWarnings("DataFlowIssue")
    void executeRejectsNullVarargsArrayItself() {
        try (KekropDatabase database =
                KekropDatabase.open(new FakeDataSource(), configNamed("primary"))) {
            assertThatThrownBy(() -> database.execute("UPDATE probe SET x = 1", (Object[]) null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Test
    @DisplayName(
            "queryAs(entityClass, sql, (Object[]) null) — same varargs-null corner — fails fast "
                    + "with an NPE")
    @SuppressWarnings("DataFlowIssue")
    void queryAsRejectsNullVarargsArrayItself() {
        try (KekropDatabase database =
                KekropDatabase.open(new FakeDataSource(), configNamed("primary"))) {
            assertThatThrownBy(() ->
                            database.queryAs(
                                    TableWiringProbeEntity.class, "SELECT 1", (Object[]) null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    // --- save(KekropEntity)/delete(KekropEntity) --------------------
    // proof that KekropDatabase.save(KekropEntity)/delete(KekropEntity) genuinely delegate to this
    // database's own CrudExecutor, reaching the resolved Dialect, not a stub returning without
    // doing
    // anything — see saveDelegatesToCrudExecutorReachingTheResolvedDialect()/
    // deleteDelegatesToCrudExecutorReachingTheResolvedDialect() below.

    /**
     * A {@link KekropEntity} carrying a settable id, standing in for what the handler generates
     * as the {@code id}/{@code kekropWriteId} backing — used only by {@link
     * #saveDelegatesToCrudExecutorReachingTheResolvedDialect}/{@link
     * #deleteDelegatesToCrudExecutorReachingTheResolvedDialect} below to reach through {@code
     * KekropDatabase.save(KekropEntity)}/{@code delete(KekropEntity)} into the real {@link
     * org.kekrop.database.core.crud.CrudExecutor} and its resolved {@link
     * org.kekrop.database.core.dialect.Dialect} — proof of genuine delegation, not a stub (precedent:
     * {@link #tableWiresControllerThroughToTheResolvedDialect}).
     */
    private static final class SaveDeleteWiringProbeEntity implements KekropEntity {
        private @Nullable Long id;

        @Override
        public @Nullable Long id() {
            return id;
        }
    }

    @BeforeAll
    static void registerSaveDeleteWiringProbeEntity() {
        EntityRegistry.register(
                SaveDeleteWiringProbeEntity.class,
                new TableMeta("save_delete_probe", SchemaMode.MANAGED, List.of(), List.of()));
        EntityRegistry.registerAccess(
                SaveDeleteWiringProbeEntity.class,
                new EntityAccess<>() {
                    @Override
                    public @Nullable Object attributeValue(
                            @NotNull SaveDeleteWiringProbeEntity entity,
                            @NotNull String attributeName) {
                        throw new UnsupportedOperationException(
                                "no attributes on this probe entity");
                    }

                    @Override
                    public void writeId(@NotNull SaveDeleteWiringProbeEntity entity, long id) {
                        entity.id = id;
                    }

                    @Override
                    public @NotNull SaveDeleteWiringProbeEntity fromRow(@NotNull ResultSet row) {
                        throw new UnsupportedOperationException("not exercised by this probe");
                    }

                    @Override
                    public @Nullable Long versionValue(
                            @NotNull SaveDeleteWiringProbeEntity entity) {
                        throw new UnsupportedOperationException(
                                "not exercised: this probe table has no version column");
                    }

                    @Override
                    public void writeVersion(
                            @NotNull SaveDeleteWiringProbeEntity entity, long version) {
                        throw new UnsupportedOperationException(
                                "not exercised: this probe table has no version column");
                    }
                });
    }

    @Test
    @DisplayName(
            "KekropDatabase.save(KekropEntity) delegates to this database's own CrudExecutor, "
                    + "reaching the resolved Dialect, not a stub returning without doing anything")
    void saveDelegatesToCrudExecutorReachingTheResolvedDialect() {
        try (KekropDatabase database =
                KekropDatabase.open(new FakeDataSource(), configNamed("primary"))) {
            SaveDeleteWiringProbeEntity entity =
                    new SaveDeleteWiringProbeEntity(); // id() == null -> INSERT

            // FakeServiceLoaderDialect.insertSql() throws UnsupportedOperationException
            // unconditionally
            // (DialectResolverTest/KekropDatabaseTest precedent: it covers name-based dialect
            // selection
            // only, never DML generation) — its propagation here, un-wrapped, all the way from
            // KekropDatabase.save(...) through CrudExecutor.save()/insert() into the database's own
            // resolved Dialect instance, is the proof that save(...) is genuinely wired end to end.
            assertThatThrownBy(() -> database.save(entity))
                    .isInstanceOf(UnsupportedOperationException.class)
                    .hasMessageContaining("covers name-based selection only");
        }
    }

    @Test
    @DisplayName(
            "KekropDatabase.delete(KekropEntity) delegates to this database's own CrudExecutor, "
                    + "reaching the resolved Dialect, not a stub returning without doing anything")
    void deleteDelegatesToCrudExecutorReachingTheResolvedDialect() {
        try (KekropDatabase database =
                KekropDatabase.open(new FakeDataSource(), configNamed("primary"))) {
            SaveDeleteWiringProbeEntity entity = new SaveDeleteWiringProbeEntity();
            entity.id = 5L; // a persisted entity, so delete() reaches the DELETE branch, not
            // CrudExecutor's
            // own "never persisted" guard

            assertThatThrownBy(() -> database.delete(entity))
                    .isInstanceOf(UnsupportedOperationException.class)
                    .hasMessageContaining("covers name-based selection only");
        }
    }

    @Test
    @DisplayName(
            "KekropDatabase.deleteIfExists(KekropEntity) delegates to this database's own CrudExecutor, "
                    + "reaching the resolved Dialect, not a stub returning without doing anything")
    void deleteIfExistsDelegatesToCrudExecutorReachingTheResolvedDialect() {
        try (KekropDatabase database =
                KekropDatabase.open(new FakeDataSource(), configNamed("primary"))) {
            SaveDeleteWiringProbeEntity entity = new SaveDeleteWiringProbeEntity();
            entity.id = 5L;

            assertThatThrownBy(() -> database.deleteIfExists(entity))
                    .isInstanceOf(UnsupportedOperationException.class)
                    .hasMessageContaining("covers name-based selection only");
        }
    }

    @Test
    @DisplayName(
            "get(null) is rejected with NullPointerException, never reported as a missing database")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void getByNameRejectsNullName() {
        assertThatThrownBy(() -> KekropDatabase.get(null)).isInstanceOf(NullPointerException.class);
    }
}
