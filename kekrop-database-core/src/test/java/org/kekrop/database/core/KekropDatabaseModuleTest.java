package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.KekropDatabaseConfigLoader;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.FakeServiceLoaderDialect;
import org.kekrop.lifecycle.KekropConfigSource;
import org.kekrop.lifecycle.KekropMissingRegistryEntryException;
import org.kekrop.lifecycle.KekropModuleRegistry;

// Pins DATABASE-CORE-MODULE-3, DATABASE-CORE-MODULE-4, DATABASE-CORE-MODULE-5,
// DATABASE-CORE-MODULE-6,
// DATABASE-CORE-MODULE-7.
/**
 * Bucket-A contract oracle for {@link KekropDatabaseModule}: the
 * database's own "visiting card" as an ordinary {@code KekropModule} participant. Every test resets
 * {@link KekropDatabase}'s static registry in {@link #resetRegistry} — process-wide state, same
 * precedent as {@link KekropDatabaseTest}.
 *
 * <p>Two connection paths are exercised, distinguished by which JDBC facility they can possibly reach:
 * {@link #registerFakeJdbcDriver} registers a driver-backed URL for the config-only path,
 * while the injected-{@link DataSource} path deliberately uses a URL no
 * driver anywhere on this classpath accepts — proving the module actually took the injected-{@code
 * DataSource} overload rather than silently falling back to building its own pool from {@code
 * config.url}, since that fallback would fail fast on a "no suitable driver" {@link SQLException}.
 */
@DisplayName("KekropDatabaseModule contract")
class KekropDatabaseModuleTest {

    /**
     * A hand-rolled {@code java.sql.Driver} test double, precedent: {@code KekropDatabaseTest}'s own
     * {@code FakeJdbcDriver} — a separate copy, not a shared one (narrow, purpose-built fakes over one
     * shared do-everything fake, {@link FakeServiceLoaderDialect}'s own precedent), registered under a
     * URL prefix distinct from every other fake driver in this module's test suite.
     */
    private static final class FakeJdbcDriver implements Driver {
        static final String URL_PREFIX = "jdbc:kekrop-module-test-driver:";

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
        for (java.util.Enumeration<Driver> drivers = DriverManager.getDrivers();
                drivers.hasMoreElements(); ) {
            Driver driver = drivers.nextElement();
            if (driver instanceof FakeJdbcDriver) {
                DriverManager.deregisterDriver(driver);
            }
        }
    }

    /**
     * A minimal injected {@link DataSource} test double, counting {@link #getConnection()} calls so a
     * test can prove it was actually used rather than silently ignored.
     */
    private static class FakeDataSource implements DataSource {

        private final AtomicInteger connectionCount = new AtomicInteger();

        int connectionCount() {
            return connectionCount.get();
        }

        @Override
        public Connection getConnection() {
            connectionCount.incrementAndGet();
            return noOpConnection();
        }

        @Override
        public Connection getConnection(String username, String password) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PrintWriter getLogWriter() {
            return null;
        }

        @Override
        public void setLogWriter(PrintWriter out) {}

        @Override
        public void setLoginTimeout(int seconds) {}

        @Override
        public int getLoginTimeout() {
            return 0;
        }

        @Override
        public Logger getParentLogger() {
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

    /** Same shape as {@code KekropDatabaseTest}'s own proxy pair — see its Javadoc for why both
     * {@code getMetaData} and the boolean-default are handled explicitly. */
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

    private static @NotNull DatabaseMetaData metadataReportingFakeMajorVersion() {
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

    /**
     * A {@link Connection} test double for {@link KekropDatabaseModule#ready}:
     * controls what {@link Connection#isValid(int)} answers (or throws), and records every
     * {@code isValid} timeout argument plus whether {@link Connection#close} was called — proving the
     * connection is always released regardless of the ping's own outcome. Separate from {@code
     * org.kekrop.database.core.connection.FakeConnection} (the {@code connection} package's own
     * pooling-mechanics double): this one is
     * scoped to the ping contract only, the same "narrow, purpose-built fake" precedent the class
     * Javadoc already names for {@link FakeJdbcDriver} vs. {@code KekropDatabaseTest}'s own.
     */
    private static final class FakeReadyConnection {
        boolean valid = true;
        @Nullable SQLException failOnIsValid;
        final List<Integer> isValidTimeouts = new java.util.ArrayList<>();
        boolean closed = false;

        @NotNull
        Connection asConnection() {
            return (Connection)
                    java.lang.reflect.Proxy.newProxyInstance(
                            Connection.class.getClassLoader(),
                            new Class<?>[] {Connection.class},
                            (proxy, method, args) -> {
                                String name = method.getName();
                                if ("isValid".equals(name)) {
                                    isValidTimeouts.add((Integer) args[0]);
                                    if (failOnIsValid != null) {
                                        throw failOnIsValid;
                                    }
                                    return valid;
                                }
                                if ("close".equals(name) && (args == null || args.length == 0)) {
                                    closed = true;
                                    return null;
                                }
                                if ("getAutoCommit".equals(name)) {
                                    return true;
                                }
                                if ("getMetaData".equals(name)) {
                                    return metadataReportingFakeMajorVersion();
                                }
                                if ("equals".equals(name) && args != null && args.length == 1) {
                                    return proxy == args[0];
                                }
                                if ("hashCode".equals(name) && (args == null || args.length == 0)) {
                                    return System.identityHashCode(proxy);
                                }
                                if ("toString".equals(name) && (args == null || args.length == 0)) {
                                    return "FakeReadyConnection";
                                }
                                // Same default as noOpConnection() above: unhandled methods (e.g.
                                // isClosed(),
                                // whatever SchemaReconciler's Dialect-driven introspection touches)
                                // return a
                                // harmless "true"/null default rather than the JDK's own zero-value
                                // default,
                                // matching this test class's existing precedent.
                                return method.getReturnType() == boolean.class ? true : null;
                            });
        }
    }

    /** A {@link DataSource} double handing out {@link FakeReadyConnection}s, or throwing on borrow. */
    private static final class FakeReadyDataSource implements DataSource {
        final FakeReadyConnection connection = new FakeReadyConnection();
        @Nullable SQLException failOnGetConnection;

        @Override
        public Connection getConnection() throws SQLException {
            if (failOnGetConnection != null) {
                throw failOnGetConnection;
            }
            return connection.asConnection();
        }

        @Override
        public Connection getConnection(String username, String password) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PrintWriter getLogWriter() {
            return null;
        }

        @Override
        public void setLogWriter(PrintWriter out) {}

        @Override
        public void setLoginTimeout(int seconds) {}

        @Override
        public int getLoginTimeout() {
            return 0;
        }

        @Override
        public Logger getParentLogger() {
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

    private static @NotNull KekropDatabaseConfig configNamed(
            @NotNull String name, @NotNull String url) {
        return new KekropDatabaseConfig(
                url, null, null, null, name, "", 10, true, SchemaChangesMode.AUTO);
    }

    private static @NotNull KekropDatabaseConfig driverBackedConfig(@NotNull String name) {
        return configNamed(name, FakeJdbcDriver.URL_PREFIX + "testdb");
    }

    /** A URL no driver on this module's test classpath (or anywhere else) accepts — see class Javadoc. */
    private static @NotNull KekropDatabaseConfig noDriverConfig(@NotNull String name) {
        return configNamed(name, "jdbc:no-such-driver-is-ever-registered-for-this-url:testdb");
    }

    @AfterEach
    void resetRegistry() {
        KekropDatabase.resetRegistry();
    }

    @Test
    @DisplayName("init() with only KekropDatabaseConfig in the registry opens the config-only path")
    void initOpensFromConfigOnlyRegistry() {
        KekropDatabaseModule module = new KekropDatabaseModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropDatabaseConfig.class, driverBackedConfig("config-only"))
                        .build();

        module.init(registry);

        assertThat(KekropDatabase.get("config-only")).isNotNull();
    }

    @Test
    @DisplayName("init() reads an optional DataSource and uses it instead of building its own pool")
    void initUsesInjectedDataSourceWhenPresent() {
        KekropDatabaseModule module = new KekropDatabaseModule();
        FakeDataSource dataSource = new FakeDataSource();
        // A driverless URL: if the module ignored the injected DataSource and fell back to the
        // config-only path, opening would fail fast on "no suitable driver" instead of succeeding.
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropDatabaseConfig.class, noDriverConfig("with-datasource"))
                        .put(DataSource.class, dataSource)
                        .build();

        assertThatCode(() -> module.init(registry)).doesNotThrowAnyException();

        assertThat(KekropDatabase.get("with-datasource")).isNotNull();
        assertThat(dataSource.connectionCount())
                .as("the registry's own DataSource must actually be used to open the database")
                .isGreaterThan(0);
    }

    /**
     * The one real environment variable that could turn {@link #missingConfigFailsWithRegistryAddressedMessage}
     * into a false pass: {@code init} is the fixed, single-argument
     * {@code KekropModule} interface method, so — unlike every {@code resolveConfig}/{@code tryLoad}
     * seam above — there is no parameter this test can use to substitute the environment {@code init}
     * itself reads. Computed from {@link KekropDatabaseConfigLoader#PREFIX} and the required key, the
     * same {@code prefix.key} &rarr; {@code PREFIX_KEY} mapping {@code KekropConfigSource} documents, so
     * this stays correct if either name ever changes rather than silently going stale as a hand-typed
     * literal.
     */
    private static final String DATABASE_URL_ENVIRONMENT_VARIABLE =
            (KekropDatabaseConfigLoader.PREFIX + ".url").toUpperCase(Locale.ROOT).replace('.', '_');

    @Test
    @DisplayName(
            "a missing KekropDatabaseConfig fails with the registry's own addressed message, "
                    + "never a second bespoke one")
    void missingConfigFailsWithRegistryAddressedMessage() {
        // This test calls the real init() — the whole point is proving THAT entry point's own
        // failure
        // is addressed correctly, not merely the resolveConfig() seam it delegates to — so, unlike
        // every
        // other test in this class, it has no way to substitute the environment init reads.
        // The one real environment variable that could turn a genuinely-missing scenario
        // into a resolved one is asserted absent first: a real DATABASE_URL is an
        // externally-controlled
        // precondition this test cannot force either way, so it is checked and skipped,
        // transparently,
        // rather than assumed away silently or allowed to produce a confusing, machine-dependent
        // failure
        // (precedent: this project's own IndexContractTest/SchemaIntrospectionIndexIT Assumptions
        // usage
        // for an identical class of externally-controlled precondition).
        Assumptions.assumeTrue(
                System.getenv(DATABASE_URL_ENVIRONMENT_VARIABLE) == null,
                DATABASE_URL_ENVIRONMENT_VARIABLE
                        + " is set in this environment; skipping to avoid a "
                        + "false result rather than silently trusting it is absent");

        KekropDatabaseModule module = new KekropDatabaseModule();
        KekropModuleRegistry emptyRegistry = KekropModuleRegistry.builder().build();

        assertThatThrownBy(() -> module.init(emptyRegistry))
                .isInstanceOf(KekropMissingRegistryEntryException.class)
                .hasMessageContaining(KekropDatabaseModule.ID)
                .hasMessageContaining(KekropDatabaseConfig.class.getName());
    }

    @Test
    @DisplayName(
            "...and the same contract is covered unconditionally too, on this module's own real "
                    + "class loader, regardless of what missingConfigFailsWithRegistryAddressedMessage's own "
                    + "assumption finds on the machine running the build")
    void resolveConfigFailsAddressedUnconditionallyOnThisModulesOwnClassLoader() {
        // Additive, not a replacement for missingConfigFailsWithRegistryAddressedMessage above:
        // that one
        // is the only test proving the real init() entry point itself propagates the failure
        // unmodified,
        // but its own Assumptions guard means it is silently absent from a run's own results on
        // exactly
        // the machines most likely to export DATABASE_URL — precisely where a regression here is
        // most
        // likely to go unnoticed. This test reaches the identical assertion through the
        // already-established
        // resolveConfig(registry, classLoader, environment) seam with an explicit Map.of(), so the
        // core
        // contract — no registry entry AND no file AND no environment fails loudly, addressed,
        // naming this
        // module — is proven on every run, never only when the build happens to have a clean
        // environment.
        // KekropDatabaseModule.class.getClassLoader() is deliberately the module's own real class
        // loader
        // (the exact one init() itself passes to resolveConfig), not the isolated, empty
        // URLClassLoader
        // resolveConfigFailsAddressedWhenBothSourcesAreEmpty above uses — so together the two tests
        // cover
        // both the "config source genuinely has nothing to read at all" case (isolated loader) and
        // the
        // "this module's own real, compiled classpath carries no kekrop.properties either" case
        // (this
        // test), rather than only ever exercising the easier, already-isolated half twice.
        KekropModuleRegistry emptyRegistry = KekropModuleRegistry.builder().build();

        assertThatThrownBy(() ->
                        KekropDatabaseModule.resolveConfig(
                                emptyRegistry,
                                KekropDatabaseModule.class.getClassLoader(),
                                Map.of()))
                .isInstanceOf(KekropMissingRegistryEntryException.class)
                .hasMessageContaining(KekropDatabaseModule.ID)
                .hasMessageContaining(KekropDatabaseConfig.class.getName());
    }

    // --- Config resolution: registry vs. shared config source fallback ---

    /**
     * A class loader serving a synthetic {@value KekropConfigSource#RESOURCE_NAME} resource with the
     * given content, delegating every other lookup to this test class's own loader — precedent:
     * {@code KekropConfigSourceTest}'s {@code FixedResourcesClassLoader} and
     * {@code KekropDatabaseConfigLoaderTest}'s identical technique, needed here because
     * {@code KekropConfigSource#forTesting} is package-private to {@code kekrop-lifecycle}. This
     * neutralizes only the classpath-file half of {@code KekropConfigSource}'s two sources — every test
     * below also passes an explicit environment map to neutralize the other half,
     * since the real process environment cannot be substituted through a class loader at all.
     * <p>
     * <b>Overrides both {@code getResourceAsStream} and {@code getResources}
     * consistently.</b> {@code KekropConfigSource#load} now reads the classpath exclusively through
     * {@code ClassLoader#getResources} (to enforce its own one-file rule); a double overriding only
     * {@code getResourceAsStream} would silently look empty to it. {@code getResourceAsStream} is kept
     * serving the identical content regardless, so this double never disagrees with itself about what it
     * serves, whichever of the two methods a caller happens to use.
     */
    private static @NotNull ClassLoader classLoaderServing(@NotNull String propertiesContent) {
        return new ClassLoader(KekropDatabaseModuleTest.class.getClassLoader()) {
            @Override
            public InputStream getResourceAsStream(String name) {
                if (KekropConfigSource.RESOURCE_NAME.equals(name)) {
                    return new ByteArrayInputStream(
                            propertiesContent.getBytes(StandardCharsets.UTF_8));
                }
                return super.getResourceAsStream(name);
            }

            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                if (KekropConfigSource.RESOURCE_NAME.equals(name)) {
                    return Collections.enumeration(List.of(fakeResourceUrl(propertiesContent)));
                }
                return super.getResources(name);
            }
        };
    }

    /**
     * Builds a {@code URL} backed by a hand-supplied {@link URLStreamHandler} so its content is served
     * straight from {@code content}, with no real file on disk — {@link URL#of(URI, URLStreamHandler)}
     * bypasses the JVM-wide handler-factory lookup entirely (same technique as
     * {@code KekropConfigSourceTest}'s own fake-resource helper in {@code kekrop-lifecycle}).
     */
    @NotNull
    private static URL fakeResourceUrl(@NotNull String content) throws MalformedURLException {
        return URL.of(
                URI.create("test:/kekrop-database-core/" + KekropConfigSource.RESOURCE_NAME),
                new URLStreamHandler() {
                    @Override
                    protected URLConnection openConnection(URL url) {
                        return new URLConnection(url) {
                            @Override
                            public void connect() {
                                // No real connection to establish - content is served directly
                                // below.
                            }

                            @Override
                            public InputStream getInputStream() {
                                return new ByteArrayInputStream(
                                        content.getBytes(StandardCharsets.UTF_8));
                            }
                        };
                    }
                });
    }

    @Test
    @DisplayName(
            "a registry entry always wins over the shared config source, even when the source "
                    + "could supply one")
    void registryEntryWinsOverConfigSource() {
        KekropDatabaseConfig fromRegistry = driverBackedConfig("registry-wins");
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropDatabaseConfig.class, fromRegistry)
                        .build();
        ClassLoader classLoaderWithUnusedFile =
                classLoaderServing(
                        "database.url=" + FakeJdbcDriver.URL_PREFIX + "should-never-be-used\n");

        // The registry short-circuits before the config source (or the environment) is ever
        // consulted,
        // so the real, uncontrolled resolveConfig(registry, classLoader) overload is fine to
        // exercise
        // directly here — nothing about the machine's own environment can perturb this assertion.
        KekropDatabaseConfig resolved =
                KekropDatabaseModule.resolveConfig(registry, classLoaderWithUnusedFile);

        assertThat(resolved).isSameAs(fromRegistry);
    }

    @Test
    @DisplayName(
            "init() falls back to the shared config source when the registry carries no "
                    + "KekropDatabaseConfig at all: hand-building the registry stays supported, "
                    + "it merely stops being mandatory")
    void resolveConfigFallsBackToConfigSourceWhenRegistryHasNone() {
        KekropModuleRegistry emptyRegistry = KekropModuleRegistry.builder().build();
        ClassLoader classLoader =
                classLoaderServing(
                        "database.url="
                                + FakeJdbcDriver.URL_PREFIX
                                + "from-config-source\n"
                                + "database.name=from-config-source\n");

        // Explicit empty environment: without it, a real DATABASE_URL/DATABASE_NAME
        // on the machine running the build could silently override the file values asserted below.
        KekropDatabaseConfig resolved =
                KekropDatabaseModule.resolveConfig(emptyRegistry, classLoader, Map.of());

        assertThat(resolved.url()).isEqualTo(FakeJdbcDriver.URL_PREFIX + "from-config-source");
        assertThat(resolved.name()).isEqualTo("from-config-source");
    }

    @Test
    @DisplayName(
            "the config-source fallback honors KekropConfigSource's own environment-over-file "
                    + "precedence — the half of the contract nothing here proved before")
    void resolveConfigFallsBackUsingEnvironmentOverride() {
        KekropModuleRegistry emptyRegistry = KekropModuleRegistry.builder().build();
        ClassLoader classLoader =
                classLoaderServing(
                        "database.url="
                                + FakeJdbcDriver.URL_PREFIX
                                + "from-file\ndatabase.name=from-file\n");
        Map<String, String> environment =
                Map.of("DATABASE_URL", FakeJdbcDriver.URL_PREFIX + "from-environment");

        KekropDatabaseConfig resolved =
                KekropDatabaseModule.resolveConfig(emptyRegistry, classLoader, environment);

        assertThat(resolved.url())
                .as("the environment entry must win over the file's own url")
                .isEqualTo(FakeJdbcDriver.URL_PREFIX + "from-environment");
        // A key with no matching environment entry still comes from the file.
        assertThat(resolved.name()).isEqualTo("from-file");
    }

    @Test
    @DisplayName(
            "resolveConfig() fails with the registry's own addressed message, naming this module, "
                    + "when neither the registry nor the config source can supply a config")
    void resolveConfigFailsAddressedWhenBothSourcesAreEmpty() throws IOException {
        KekropModuleRegistry emptyRegistry = KekropModuleRegistry.builder().build();
        // An empty class loader (no parent, no classpath entries): the config source finds no
        // kekrop.properties. Explicit empty environment is what actually makes this
        // deterministic: without it, a real DATABASE_URL on the machine running the build would
        // still
        // resolve, since the environment is checked regardless of whether the file exists.
        try (URLClassLoader emptyClassLoader = new URLClassLoader(new URL[0], null)) {
            assertThatThrownBy(() ->
                            KekropDatabaseModule.resolveConfig(
                                    emptyRegistry, emptyClassLoader, Map.of()))
                    .isInstanceOf(KekropMissingRegistryEntryException.class)
                    .hasMessageContaining(KekropDatabaseModule.ID)
                    .hasMessageContaining(KekropDatabaseConfig.class.getName());
        }
    }

    @Test
    @DisplayName("shutdown() closes exactly the database this module opened")
    void shutdownClosesTheOpenedDatabase() {
        KekropDatabaseModule module = new KekropDatabaseModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropDatabaseConfig.class, driverBackedConfig("to-close"))
                        .build();
        module.init(registry);
        assertThat(KekropDatabase.get("to-close")).isNotNull();

        module.shutdown();

        assertThatThrownBy(() -> KekropDatabase.get("to-close"))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName("shutdown() before init() is a harmless no-op")
    void shutdownBeforeInitIsNoOp() {
        assertThatCode(() -> new KekropDatabaseModule().shutdown()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "the hand-opened path is unaffected: open/get/close still work with the module unused")
    void handOpenedPathIsUnaffected() {
        KekropDatabase database =
                KekropDatabase.open(new FakeDataSource(), driverBackedConfig("manual"));

        assertThat(KekropDatabase.get("manual")).isSameAs(database);

        database.close();

        assertThatThrownBy(() -> KekropDatabase.get("manual"))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName(
            "running the loader AND opening by hand under the same name is addressed, not accidental: "
                    + "whichever runs second fails fast with the existing duplicate-name diagnostic")
    void loaderThenManualOpenUnderSameNameFailsAddressed() {
        KekropDatabaseModule module = new KekropDatabaseModule();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropDatabaseConfig.class, driverBackedConfig("shared-name"))
                        .build();
        module.init(registry);

        assertThatThrownBy(
                        () -> {
                            // try-with-resources here is defensive, not load-bearing: open() is
                            // expected to throw on
                            // the duplicate name before ever returning, so no KekropDatabase
                            // instance is actually
                            // created to close.
                            try (KekropDatabase unreachable =
                                    KekropDatabase.open(
                                            new FakeDataSource(),
                                            driverBackedConfig("shared-name"))) {
                                fail(
                                        "open() under an already-registered name must throw before returning: "
                                                + unreachable);
                            }
                        })
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("shared-name");
    }

    // --- ready ---

    @Test
    @DisplayName("ready() is false before init() has opened the database")
    void readyIsFalseBeforeInit() {
        assertThat(new KekropDatabaseModule().ready()).isFalse();
    }

    @Test
    @DisplayName(
            "ready() pings a pooled connection with the fixed 1-second timeout, and is true "
                    + "when isValid() answers true, always releasing the connection")
    void readyIsTrueOnValidConnectionAndReleasesIt() {
        KekropDatabaseModule module = new KekropDatabaseModule();
        FakeReadyDataSource dataSource = new FakeReadyDataSource();
        dataSource.connection.valid = true;
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropDatabaseConfig.class, noDriverConfig("ready-valid"))
                        .put(DataSource.class, dataSource)
                        .build();
        module.init(registry);
        // init() itself already borrowed/released a connection for schema reconciliation — reset
        // the
        // tracking so the assertions below observe only ready()'s own borrow/ping/release.
        dataSource.connection.isValidTimeouts.clear();
        dataSource.connection.closed = false;

        boolean ready = module.ready();

        assertThat(ready).isTrue();
        assertThat(dataSource.connection.isValidTimeouts)
                .as("isValid() must be called with the fixed timeout")
                .containsExactly(KekropDatabaseModule.READY_PING_TIMEOUT_SECONDS);
        assertThat(dataSource.connection.closed)
                .as("the borrowed connection must always be released")
                .isTrue();
    }

    @Test
    @DisplayName("ready() is false when isValid() answers false, still releasing the connection")
    void readyIsFalseWhenConnectionIsInvalid() {
        KekropDatabaseModule module = new KekropDatabaseModule();
        FakeReadyDataSource dataSource = new FakeReadyDataSource();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropDatabaseConfig.class, noDriverConfig("ready-invalid"))
                        .put(DataSource.class, dataSource)
                        .build();
        module.init(registry);
        dataSource.connection.closed = false;
        dataSource.connection.valid = false;

        assertThat(module.ready()).isFalse();
        assertThat(dataSource.connection.closed).isTrue();
    }

    @Test
    @DisplayName(
            "ready() is false, never throwing, when borrowing a connection from the pool fails")
    void readyIsFalseWhenBorrowThrows() {
        KekropDatabaseModule module = new KekropDatabaseModule();
        FakeReadyDataSource dataSource = new FakeReadyDataSource();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropDatabaseConfig.class, noDriverConfig("ready-borrow-throws"))
                        .put(DataSource.class, dataSource)
                        .build();
        module.init(registry);
        // Set only after init() has already opened the database — init() itself borrows a
        // connection
        // for schema reconciliation, and this scenario is about ready()'s own borrow failing, not
        // init()'s.
        dataSource.failOnGetConnection = new SQLException("pool exhausted");

        assertThatCode(module::ready).doesNotThrowAnyException();
        assertThat(module.ready()).isFalse();
    }

    @Test
    @DisplayName("ready() is false, never throwing, when isValid() itself throws")
    void readyIsFalseWhenIsValidThrows() {
        KekropDatabaseModule module = new KekropDatabaseModule();
        FakeReadyDataSource dataSource = new FakeReadyDataSource();
        dataSource.connection.failOnIsValid = new SQLException("connection is dead");
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropDatabaseConfig.class, noDriverConfig("ready-isvalid-throws"))
                        .put(DataSource.class, dataSource)
                        .build();
        module.init(registry);

        assertThat(module.ready()).isFalse();
        assertThat(dataSource.connection.closed)
                .as("the connection must still be released after a failed ping")
                .isTrue();
    }

    @Test
    @DisplayName("ready() is false again from the moment shutdown() begins")
    void readyIsFalseAfterShutdown() {
        KekropDatabaseModule module = new KekropDatabaseModule();
        FakeReadyDataSource dataSource = new FakeReadyDataSource();
        KekropModuleRegistry registry =
                KekropModuleRegistry.builder()
                        .put(KekropDatabaseConfig.class, noDriverConfig("ready-after-shutdown"))
                        .put(DataSource.class, dataSource)
                        .build();
        module.init(registry);
        assertThat(module.ready()).isTrue();

        module.shutdown();

        assertThat(module.ready()).isFalse();
    }

    @Test
    @DisplayName("...and the reverse ordering is addressed the same way")
    void manualOpenThenLoaderUnderSameNameFailsAddressed() {
        try (KekropDatabase database =
                KekropDatabase.open(new FakeDataSource(), driverBackedConfig("shared-name-2"))) {
            assertThat(KekropDatabase.get("shared-name-2")).isSameAs(database);

            KekropDatabaseModule module = new KekropDatabaseModule();
            KekropModuleRegistry registry =
                    KekropModuleRegistry.builder()
                            .put(KekropDatabaseConfig.class, driverBackedConfig("shared-name-2"))
                            .build();

            assertThatThrownBy(() -> module.init(registry))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("shared-name-2");
        }
    }
}
