package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.database.postgres.PostgresDialect;
import org.kekrop.database.testkit.ConnectionSettings;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The published testkit fixture's own live-database oracle.
 *
 * <p>{@code kekrop-database-testkit}'s unit tests cover everything decided before a connection is
 * attempted — settings resolution, the fail-fast message, the builder's validation. {@link
 * KekropDatabaseExtension}'s own JUnit lifecycle cannot be covered there: it needs a real PostgreSQL.
 * This class is that coverage, and it is the concrete form of the dogfooding argument rests
 * on — the framework consuming the artifact it publishes, against the same rig CI already runs.
 *
 * <p><b>Deliberately configured exactly the way an external consumer would configure it</b>: a
 * {@code static} field registered with {@code @RegisterExtension}, naming this repository's own three
 * environment variables, because the testkit imposes no variable naming of its own. The variable names
 * come from {@link ItDatabaseSettings} rather than being spelled out again here, so this class can never
 * drift from the rig's own binding table. <b>No default is given for any of the three</b> —
 * a hardcoded default would silently keep this suite on mode 1 even with no variables set, exactly the
 * trap {@code ItDatabaseSettings}' own Javadoc records; leaving them unset lets the same automatic rule
 * this suite exists to prove — environment first, a self-started container second — actually run here
 * too, on a database of its own rather than the rig's shared run-scoped one (see the next paragraph).
 *
 * <p><b>Its own database name</b> ({@code kekrop-it-testkit}) rather than the framework default: the
 * name is the key a {@code KekropDatabase} is registered, and taking a distinct one keeps this
 * suite from ever colliding with anything another {@code *IT} in this module opens.
 *
 * <p>Registry hygiene: {@code DATABASE-IT-SUITES-7}.
 *
 * <p>Lifecycle under test: {@code DATABASE-IT-SUITES-3}.
 *
 */
// Pins DATABASE-IT-SUITES-3
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class KekropDatabaseExtensionIT {

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE =
            KekropDatabaseExtension.builder()
                    .jdbcUrlVariable(ItDatabaseSettings.ENV_JDBC_URL)
                    .userVariable(ItDatabaseSettings.ENV_USER)
                    .passwordVariable(ItDatabaseSettings.ENV_PASSWORD)
                    .databaseName("kekrop-it-testkit")
                    .build();

    // Hands the test its own ExtensionContext (JUnit does not inject one), standing in for the
    // "caller that holds a context but no KekropDatabase parameter" that database(context) serves.
    @RegisterExtension
    static final ParameterResolver CONTEXT_RESOLVER =
            new ParameterResolver() {
                @Override
                public boolean supportsParameter(
                        @NotNull ParameterContext parameterContext,
                        @NotNull ExtensionContext extensionContext) {
                    return parameterContext.getParameter().getType() == ExtensionContext.class;
                }

                @Override
                public @NotNull Object resolveParameter(
                        @NotNull ParameterContext parameterContext,
                        @NotNull ExtensionContext extensionContext) {
                    return extensionContext;
                }
            };

    // Set by @Order(1) and checked first thing in @Order(2), so the latter's assertion is never
    // vacuous:
    // without this guard, running @Order(2) alone (a test-filter run) or a failed @Order(1) would
    // leave
    // the marker table absent for a reason that has nothing to do with the schema reset.
    private static boolean markerTableCreated;

    // Captured by the @BeforeEach/@AfterEach hooks below and asserted by @Order(4) - see that test
    // for
    // what the pair proves and why neither hook asserts anything itself.
    private static @Nullable KekropDatabase injectedIntoBeforeEach;
    private static boolean afterEachReceivedAnInjectedDatabase;

    /**
     * Captures the instance the fixture resolves into a {@code @BeforeEach} parameter. It asserts
     * nothing itself: a failure raised here would be reported against whichever test happened to run
     * next, naming a lifecycle method rather than the property under test. {@link
     * #resolvesTheSamePerTestDatabaseIntoBeforeEachAndAfterEachAsIntoTheTestItself} is where the
     * captured value is judged.
     */
    @BeforeEach
    void capturesTheDatabaseResolvedIntoBeforeEach(KekropDatabase database) {
        injectedIntoBeforeEach = database;
    }

    /**
     * The {@code @AfterEach} half of the same capture, plus the one assertion that can only be made
     * here: this position runs before the fixture's own {@code afterEach} callback closes the database,
     * so the instance it receives must still be the very one the test body used. Recording that it ran
     * at all is left to {@link #resolvesTheSamePerTestDatabaseIntoBeforeEachAndAfterEachAsIntoTheTestItself},
     * because a flag nobody checks proves nothing.
     */
    @AfterEach
    void capturesTheDatabaseResolvedIntoAfterEach(KekropDatabase database) {
        afterEachReceivedAnInjectedDatabase = true;
        assertThat(database)
                .as("@AfterEach must receive the same open KekropDatabase the test body had")
                .isSameAs(injectedIntoBeforeEach);
    }

    // Pins DATABASE-TESTKIT-FIXTURE-3
    // Pins DATABASE-TESTKIT-FIXTURE-2
    @Test
    @Order(1)
    void resolvesAnOpenKekropDatabaseAsATestParameterAndItsRawLaneReachesTheLiveServer(
            KekropDatabase database) {
        assertThat(database).isNotNull();

        // The raw lane against the live server: the injected instance is genuinely open, pooled and
        // pointed at a real PostgreSQL, not merely a non-null object.
        database.execute("CREATE TABLE testkit_marker (id int)");
        database.execute("INSERT INTO testkit_marker (id) VALUES (?)", 7);
        List<KekropRow> rows = database.query("SELECT id FROM testkit_marker");
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getInteger("id")).isEqualTo(7);

        markerTableCreated = true;
    }

    // Pins DATABASE-TESTKIT-FIXTURE-2
    @Test
    @Order(2)
    void resetsThePublicSchemaBetweenTestMethods(KekropDatabase database) {
        assertThat(markerTableCreated)
                .as(
                        "@Order(1) must have created testkit_marker: without it this test proves nothing")
                .isTrue();

        // The fixture's beforeEach ran "DROP SCHEMA IF EXISTS public CASCADE; CREATE SCHEMA
        // public;"
        // before opening this test's database, so the previous test's table is gone - the per-test
        // isolation this rig depends on, proved through the published fixture rather than assumed
        // from
        // its Javadoc.
        assertThatThrownBy(() -> database.query("SELECT id FROM testkit_marker"))
                .isInstanceOf(KekropDatabaseException.class);
    }

    // Pins DATABASE-TESTKIT-FIXTURE-6
    @Test
    @Order(3)
    void exposesTheResolvedSettingsForARawJdbcAssertionBesideTheFrameworkPath()
            throws SQLException {
        // settings() is the testkit's documented escape hatch for a test that needs its own
        // java.sql.Connection beside the framework path - this rig's own PostgresItExtension is the
        // motivating case, so the hatch is worth proving rather than trusting.
        ConnectionSettings settings = DATABASE.settings();
        assertThat(settings.jdbcUrl()).startsWith("jdbc:postgresql://");

        // Opened FROM `settings` itself, via the testkit's own ConnectionSettings.openConnection()
        // - not via ItDatabaseSettings.open. DATABASE and ItDatabaseSettings are
        // two independent TestDatabaseProvider resolutions; before both fell back to the identical
        // hardcoded default when no variable was set, so they coincidentally named the same
        // externally-provisioned database. Now that either one may self-start its own container,
        // that
        // coincidence is gone - a raw connection has to be opened against THIS test's own resolved
        // settings to still prove what the assertion below claims.
        try (Connection connection = settings.openConnection();
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT current_database()")) {
            assertThat(rows.next()).isTrue();
            // Both paths address the same physical database: the database name in the JDBC URL the
            // fixture resolved is the one the server itself reports back on a connection opened
            // independently.
            assertThat(databaseNameIn(settings.jdbcUrl()))
                    .as(
                            "the resolved JDBC URL must name the database the server reports as current")
                    .isEqualTo(rows.getString(1));
        }
    }

    // Pins DATABASE-TESTKIT-FIXTURE-3
    @Test
    @Order(4)
    void resolvesTheSamePerTestDatabaseIntoBeforeEachAndAfterEachAsIntoTheTestItself(
            KekropDatabase database) {
        // names three resolvable positions - @Test, @BeforeEach, @AfterEach - and
        // KekropDatabaseExtension's own Javadoc repeats them in the message it throws for the two
        // it
        // deliberately does not support. Only the @Test position was exercised live before this
        // test;
        // the other two cannot be covered by the testkit's unit tests at all, because resolving a
        // parameter needs JUnit's real lifecycle and an open database behind it.
        assertThat(injectedIntoBeforeEach)
                .as("@BeforeEach must receive the same open KekropDatabase this test body has")
                .isSameAs(database);

        // Set by the previous test's @AfterEach, not by this one's - @AfterEach has not run yet for
        // the
        // test currently executing. @Order pins that "previous test" exists at all.
        assertThat(afterEachReceivedAnInjectedDatabase)
                .as("an earlier test's @AfterEach must have had a KekropDatabase resolved into it")
                .isTrue();

        // The instance is not merely resolvable, it is usable: still open and still pointed at the
        // freshly-reset schema this test's own beforeEach produced.
        database.execute("CREATE TABLE testkit_lifecycle_marker (id int)");
        assertThat(database.query("SELECT id FROM testkit_lifecycle_marker")).isEmpty();
    }

    // Pins DATABASE-TESTKIT-BUILDER-6
    @Test
    @Order(5)
    void opensTheDatabaseWithTheAcquiredSettingsTheCallersNameAndTheFixturesOwnContract(
            KekropDatabase database) {
        // The KekropDatabaseConfig the fixture built for this test, read back from the database it
        // opened:
        // the acquired URL and credentials, the builder's name (and its untouched default prefix),
        // the
        // framework defaults for pool size and orphan dropping, no dialect key (the resolver picks
        // the one
        // on the classpath) and - explicitly, never the STRICT default - AUTO schema changes.
        ConnectionSettings acquired = DATABASE.settings();
        KekropDatabaseConfig config = database.config();

        assertThat(config.url()).isEqualTo(acquired.jdbcUrl());
        assertThat(config.user()).isEqualTo(acquired.user());
        assertThat(config.password()).isEqualTo(acquired.password());
        assertThat(config.name()).isEqualTo("kekrop-it-testkit");
        assertThat(config.tableNamePrefix())
                .isEqualTo(KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX);
        assertThat(config.dialect()).as("null, so DialectResolver auto-selects").isNull();
        assertThat(database.dialect()).isInstanceOf(PostgresDialect.class);
        assertThat(config.poolSize()).isEqualTo(KekropDatabaseConfig.DEFAULT_POOL_SIZE);
        assertThat(config.schemaDropOrphans())
                .isEqualTo(KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS);
        assertThat(config.schemaChanges())
                .isEqualTo(SchemaChangesMode.AUTO)
                .isNotEqualTo(KekropDatabaseConfig.DEFAULT_SCHEMA_CHANGES);
    }

    // Pins DATABASE-TESTKIT-FIXTURE-13
    @Test
    @Order(6)
    void databaseAccessorReturnsTheInstanceTheParameterResolvesTo(
            KekropDatabase database, ExtensionContext context) {
        assertThat(DATABASE.database(context))
                .as("database(context) must return the very instance the parameter resolved to")
                .isSameAs(database)
                .isSameAs(injectedIntoBeforeEach);
    }

    /**
     * The database name a PostgreSQL JDBC URL names: the last path segment, with any query string
     * dropped.
     *
     * <p>Deliberately not {@code endsWith("/" + name)}. The env bridge is exactly that — a bridge: the
     * URL is supplied from outside this module and its shape is nobody here's to assume. A stand
     * reached as {@code .../kekrop_it?ssl=true} or {@code ?currentSchema=...} is an ordinary
     * configuration, and a tail comparison would fail against it inside a standing build gate, with a
     * message naming neither the query string nor the real cause. The cross-check itself is kept: two
     * independent paths addressing one physical database is worth pinning.
     */
    private static @NotNull String databaseNameIn(@NotNull String jdbcUrl) {
        int queryStart = jdbcUrl.indexOf('?');
        String path = (queryStart >= 0) ? jdbcUrl.substring(0, queryStart) : jdbcUrl;
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
