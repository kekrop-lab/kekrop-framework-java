package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.it.ItDatabaseSettings;
import org.kekrop.database.it.PostgresItExtension;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-PostgreSQL proof of the {@code TRGM_OPS} GIN index and of the {@code pg_trgm} prerequisite step,
 * end to end through {@link SchemaReconciler}: the extension is ensured before any other statement and only
 * when a {@code MANAGED} table declares such an index, the index is created with the access method {@code
 * gin} and the operator class {@code gin_trgm_ops}, an unchanged index plans nothing further, a removed
 * index is dropped while the extension stays, the planner can use the index for a substring {@code ILIKE},
 * and a database user that may not create the extension fails reconciliation naming {@code pg_trgm} before
 * any table is created. Every test starts with the extension dropped.
 *
 * <p>The statements are observed by wrapping the real connection in a recording proxy: every SQL text the
 * reconciler executes through {@code Statement.execute} or queues through {@code Statement.addBatch} is one
 * entry, in execution order (the plan is a batch, {@code DATABASE-CORE-RECONCILE-10}). The prerequisite
 * step has no fixed Java type, so it is pinned only by the SQL it executes. Same package/seam precedent as
 * {@link GinIndexReconciliationIT}: the package-private {@code reconcile(Dialect, Connection,
 * KekropDatabaseConfig, List)} overload, so no process-wide registry is touched.
 */
@ExtendWith(PostgresItExtension.class)
class TrgmIndexReconciliationIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String EXTENSION_SQL = "CREATE EXTENSION IF NOT EXISTS pg_trgm";

    private static final String TABLE = "trgm_docs";

    private static final String ROLE = "kekrop_trgm_limited";

    private static final String ROLE_PASSWORD = "kekrop-trgm-limited-pw";

    private static final AttributeMeta NAME =
            new AttributeMeta("name", ColumnType.STRING, 50, -1, -1, false, null);

    private static final AttributeMeta BODY =
            new AttributeMeta("body", ColumnType.TEXT, -1, -1, -1, false, null);

    // Pins DATABASE-CORE-RECONCILE-25, DATABASE-POSTGRES-DDL-24, DATABASE-POSTGRES-DDL-23,
    // DATABASE-POSTGRES-INTROSPECT-19.
    @Test
    void reconcileEnsuresTheExtensionFirstThenCreatesTheTableAndTheTrgmIndex(Connection connection)
            throws SQLException {
        dropExtension(connection);

        List<String> executed =
                reconcile(
                        connection,
                        SchemaChangesMode.AUTO,
                        table(TABLE, SchemaMode.MANAGED, trgmIndex("name"), trgmIndex("body")));

        assertThat(executed.getFirst())
                .as("the prerequisite step runs before every other statement of the reconciliation")
                .isEqualTo(EXTENSION_SQL);
        assertThat(extensionStatements(executed)).hasSize(1);
        assertThat(executed).anyMatch(sql -> sql.startsWith("CREATE TABLE " + TABLE));
        assertThat(extensionInstalled(connection)).isTrue();
        List<CatalogIndex> indexes = catalogIndexes(connection, TABLE);
        assertThat(indexes).hasSize(2);
        assertThat(indexes)
                .allSatisfy(index -> {
                    assertThat(index.accessMethod()).isEqualTo("gin");
                    assertThat(index.operatorClass()).isEqualTo("gin_trgm_ops");
                    assertThat(index.unique()).isFalse();
                    assertThat(index.definition()).contains("USING gin").contains("gin_trgm_ops");
                });
    }

    // Pins DATABASE-CORE-RECONCILE-25, DATABASE-CORE-STRICT-5.
    @Test
    void strictModeEnsuresTheExtensionAndCreatesTheIndexWithoutAnyChangeLogEntry(
            Connection connection) throws SQLException {
        dropExtension(connection);

        List<String> executed =
                reconcile(
                        connection,
                        SchemaChangesMode.STRICT,
                        table(TABLE, SchemaMode.MANAGED, trgmIndex("name")));

        assertThat(executed.getFirst()).isEqualTo(EXTENSION_SQL);
        assertThat(extensionInstalled(connection)).isTrue();
        assertThat(catalogIndexes(connection, TABLE)).hasSize(1);
    }

    // Pins DATABASE-CORE-RECONCILE-25.
    @Test
    void twoManagedTablesDeclaringTrgmIndexesPlanTheExtensionStepExactlyOnce(Connection connection)
            throws SQLException {
        dropExtension(connection);

        List<String> executed =
                reconcile(
                        connection,
                        SchemaChangesMode.AUTO,
                        table("trgm_first", SchemaMode.MANAGED, trgmIndex("name")),
                        table("trgm_second", SchemaMode.MANAGED, trgmIndex("body")));

        assertThat(executed.getFirst()).isEqualTo(EXTENSION_SQL);
        assertThat(extensionStatements(executed)).hasSize(1);
        assertThat(catalogIndexes(connection, "trgm_first")).hasSize(1);
        assertThat(catalogIndexes(connection, "trgm_second")).hasSize(1);
    }

    // Pins DATABASE-CORE-RECONCILE-25, DATABASE-CORE-RECONCILE-6, DATABASE-POSTGRES-INTROSPECT-19.
    @Test
    void anUnchangedTrgmIndexPlansNothingFurtherOnASecondRun(Connection connection)
            throws SQLException {
        dropExtension(connection);
        TableMeta desired = table(TABLE, SchemaMode.MANAGED, trgmIndex("name"));
        reconcile(connection, SchemaChangesMode.AUTO, desired);
        String indexName = catalogIndexes(connection, TABLE).getFirst().name();

        List<String> second = reconcile(connection, SchemaChangesMode.AUTO, desired);

        assertThat(second)
                .as("an unchanged TRGM_OPS index is a no-op: no table or index statement")
                .filteredOn(sql -> !sql.equals(EXTENSION_SQL))
                .isEmpty();
        assertThat(catalogIndexes(connection, TABLE))
                .extracting(CatalogIndex::name)
                .containsExactly(indexName);
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-19, DATABASE-CORE-RECONCILE-6.
    @Test
    void aHandMadeTrgmIndexUnderAnyNameMatchesTheModelByDefinition(Connection connection)
            throws SQLException {
        dropExtension(connection);
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION pg_trgm");
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "name varchar(50), body text)");
            statement.execute(
                    "CREATE INDEX hand_made_trgm ON " + TABLE + " USING gin (name gin_trgm_ops)");
        }

        List<String> executed =
                reconcile(
                        connection,
                        SchemaChangesMode.AUTO,
                        table(TABLE, SchemaMode.MANAGED, trgmIndex("name")));

        assertThat(executed).filteredOn(sql -> !sql.equals(EXTENSION_SQL)).isEmpty();
        assertThat(catalogIndexes(connection, TABLE))
                .extracting(CatalogIndex::name)
                .containsExactly("hand_made_trgm");
    }

    // Pins DATABASE-CORE-RECONCILE-26, DATABASE-CORE-RECONCILE-25, DATABASE-CORE-RECONCILE-6.
    @Test
    void removingTheLastTrgmIndexFromTheModelDropsTheIndexAndLeavesTheExtension(
            Connection connection) throws SQLException {
        dropExtension(connection);
        reconcile(
                connection,
                SchemaChangesMode.AUTO,
                table(TABLE, SchemaMode.MANAGED, trgmIndex("name")));
        assertThat(catalogIndexes(connection, TABLE)).hasSize(1);

        List<String> executed =
                reconcile(connection, SchemaChangesMode.AUTO, table(TABLE, SchemaMode.MANAGED));

        assertThat(executed).filteredOn(sql -> sql.startsWith("DROP INDEX")).hasSize(1);
        assertThat(executed)
                .as(
                        "the model declares no TRGM_OPS index any more: no extension statement at all, "
                                + "although the index existed in the database")
                .noneMatch(sql -> sql.toUpperCase().contains("EXTENSION"));
        assertThat(catalogIndexes(connection, TABLE)).isEmpty();
        assertThat(extensionInstalled(connection))
                .as("the framework never drops the extension")
                .isTrue();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-POSTGRES-NAMING-13.
    @Test
    void switchingABtreeIndexToTrgmPlansExactlyOneDropAndOneCreateAfterTheExtensionStep(
            Connection connection) throws SQLException {
        dropExtension(connection);
        reconcile(
                connection,
                SchemaChangesMode.AUTO,
                table(TABLE, SchemaMode.MANAGED, new IndexMeta(List.of("name"), false, "")));

        List<String> executed =
                reconcile(
                        connection,
                        SchemaChangesMode.AUTO,
                        table(TABLE, SchemaMode.MANAGED, trgmIndex("name")));

        assertThat(executed.getFirst()).isEqualTo(EXTENSION_SQL);
        assertThat(executed.subList(1, executed.size())).hasSize(2);
        assertThat(executed.get(1)).startsWith("DROP INDEX");
        assertThat(executed.get(2))
                .startsWith("CREATE INDEX")
                .contains("USING gin")
                .contains("gin_trgm_ops");
        assertThat(catalogIndexes(connection, TABLE))
                .singleElement()
                .satisfies(index -> assertThat(index.operatorClass()).isEqualTo("gin_trgm_ops"));
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-CORE-RECONCILE-26.
    @Test
    void switchingATrgmIndexToBtreePlansExactlyOneDropAndOneCreateAndNoExtensionStatement(
            Connection connection) throws SQLException {
        dropExtension(connection);
        reconcile(
                connection,
                SchemaChangesMode.AUTO,
                table(TABLE, SchemaMode.MANAGED, trgmIndex("name")));

        List<String> executed =
                reconcile(
                        connection,
                        SchemaChangesMode.AUTO,
                        table(
                                TABLE,
                                SchemaMode.MANAGED,
                                new IndexMeta(List.of("name"), false, "")));

        assertThat(executed).hasSize(2);
        assertThat(executed.get(0)).startsWith("DROP INDEX");
        assertThat(executed.get(1)).startsWith("CREATE INDEX");
        assertThat(executed).noneMatch(sql -> sql.toUpperCase().contains("EXTENSION"));
        assertThat(extensionInstalled(connection)).isTrue();
    }

    // Pins DATABASE-CORE-RECONCILE-25.
    @Test
    void aModelWithoutAnyTrgmIndexExecutesNoExtensionStatement(Connection connection)
            throws SQLException {
        dropExtension(connection);
        TableMeta desired =
                new TableMeta(
                        TABLE,
                        SchemaMode.MANAGED,
                        List.of(NAME, BODY),
                        List.of(
                                new IndexMeta(List.of("name"), false, ""),
                                new IndexMeta(List.of("body"), false, "body IS NOT NULL")));

        List<String> executed = reconcile(connection, SchemaChangesMode.AUTO, desired);

        assertThat(executed).isNotEmpty();
        assertThat(executed).noneMatch(sql -> sql.toUpperCase().contains("EXTENSION"));
        assertThat(extensionInstalled(connection)).isFalse();
    }

    // Pins DATABASE-CORE-RECONCILE-25, DATABASE-CORE-RECONCILE-3.
    @Test
    void aManualTableDeclaringATrgmIndexNeverTriggersTheExtensionStep(Connection connection)
            throws SQLException {
        dropExtension(connection);

        List<String> executed =
                reconcile(
                        connection,
                        SchemaChangesMode.AUTO,
                        table("trgm_manual", SchemaMode.MANUAL, trgmIndex("name")),
                        table("trgm_plain", SchemaMode.MANAGED));

        assertThat(executed).noneMatch(sql -> sql.toUpperCase().contains("EXTENSION"));
        assertThat(executed).noneMatch(sql -> sql.contains("trgm_manual"));
        assertThat(extensionInstalled(connection)).isFalse();
    }

    // Pins DATABASE-CORE-RECONCILE-25, DATABASE-CORE-STRICT-4.
    @Test
    void aStrictPlanRefusedAsDestructiveExecutesNothingTheExtensionStepIncluded(
            Connection connection) throws SQLException {
        dropExtension(connection);
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE trgm_conflict (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "label text)");
            statement.execute("INSERT INTO trgm_conflict (label) VALUES ('alpha')");
        }
        TableMeta destructive =
                new TableMeta(
                        "trgm_conflict",
                        SchemaMode.MANAGED,
                        List.of(
                                new AttributeMeta(
                                        "label", ColumnType.INT, -1, -1, -1, false, null)),
                        List.of());
        List<String> executed = new ArrayList<>();

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                DIALECT,
                                recording(connection, executed),
                                config(SchemaChangesMode.STRICT),
                                List.of(
                                        table(TABLE, SchemaMode.MANAGED, trgmIndex("name")),
                                        destructive)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("strict");

        assertThat(executed)
                .as("a refused strict plan executes nothing, the extension step included")
                .isEmpty();
        assertThat(extensionInstalled(connection)).isFalse();
        assertThat(tableExists(connection, TABLE)).isFalse();
    }

    // Pins DATABASE-POSTGRES-DDL-23, DATABASE-POSTGRES-INTROSPECT-19.
    @Test
    void thePlannerUsesTheTrgmIndexForASubstringIlikeOverAStringAndATextColumn(
            Connection connection) throws SQLException {
        dropExtension(connection);
        reconcile(
                connection,
                SchemaChangesMode.AUTO,
                table(TABLE, SchemaMode.MANAGED, trgmIndex("name"), trgmIndex("body")));
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "INSERT INTO "
                            + TABLE
                            + " (name, body) VALUES "
                            + "('Elfin', 'an elf in the woods'), ('Dwarf', 'a dwarf in the hills'), "
                            + "('Human', 'a human in the town')");
            statement.execute("SET enable_seqscan = off");
        }
        List<CatalogIndex> indexes = catalogIndexes(connection, TABLE);
        assertThat(indexes).hasSize(2);

        String namePlan =
                explain(connection, "SELECT id FROM " + TABLE + " WHERE name ILIKE '%elf%'");
        String bodyPlan =
                explain(connection, "SELECT id FROM " + TABLE + " WHERE body ILIKE '%elf%'");

        assertThat(indexes)
                .allSatisfy(index -> assertThat(index.operatorClass()).isEqualTo("gin_trgm_ops"));
        String nameIndex =
                indexes.stream()
                        .filter(index -> index.definition().contains("(name "))
                        .findFirst()
                        .orElseThrow()
                        .name();
        String bodyIndex =
                indexes.stream()
                        .filter(index -> index.definition().contains("(body "))
                        .findFirst()
                        .orElseThrow()
                        .name();
        assertThat(namePlan).as("EXPLAIN of the STRING column ILIKE").contains(nameIndex);
        assertThat(bodyPlan).as("EXPLAIN of the TEXT column ILIKE").contains(bodyIndex);
    }

    // Pins DATABASE-POSTGRES-DDL-23, DATABASE-POSTGRES-INTROSPECT-19.
    @Test
    void aPartialTrgmIndexIsCreatedWithItsPredicateAndASecondRunPlansNothingFurther(
            Connection connection) throws SQLException {
        dropExtension(connection);
        TableMeta desired =
                table(
                        TABLE,
                        SchemaMode.MANAGED,
                        new IndexMeta(
                                List.of("body"),
                                false,
                                "body IS NOT NULL",
                                IndexMethod.GIN,
                                GinOperatorClass.TRGM_OPS));

        reconcile(connection, SchemaChangesMode.AUTO, desired);

        assertThat(catalogIndexes(connection, TABLE))
                .singleElement()
                .satisfies(index -> {
                    assertThat(index.accessMethod()).isEqualTo("gin");
                    assertThat(index.operatorClass()).isEqualTo("gin_trgm_ops");
                    assertThat(index.definition()).contains("WHERE");
                });
        assertThat(reconcile(connection, SchemaChangesMode.AUTO, desired))
                .filteredOn(sql -> !sql.equals(EXTENSION_SQL))
                .isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-27, DATABASE-CORE-RECONCILE-12, DATABASE-CORE-RECONCILE-25.
    @Test
    void anExtensionTheUserMayNotCreateFailsReconciliationNamingPgTrgmBeforeAnyTableIsCreated(
            Connection connection) throws SQLException {
        dropExtension(connection);
        createLimitedRole(connection);
        try (Connection limited = openAsLimitedRole()) {
            List<String> executed = new ArrayList<>();

            assertThatThrownBy(() ->
                            SchemaReconciler.reconcile(
                                    DIALECT,
                                    recording(limited, executed),
                                    config(SchemaChangesMode.AUTO),
                                    List.of(
                                            table(TABLE, SchemaMode.MANAGED, trgmIndex("name")),
                                            table("trgm_other", SchemaMode.MANAGED))))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("pg_trgm")
                    .hasCauseInstanceOf(SQLException.class);

            assertThat(executed)
                    .as("only the failing prerequisite step was attempted")
                    .containsExactly(EXTENSION_SQL);
        } finally {
            dropLimitedRole(connection);
        }
        assertThat(extensionInstalled(connection)).isFalse();
        assertThat(tableExists(connection, TABLE)).isFalse();
        assertThat(tableExists(connection, "trgm_other")).isFalse();
    }

    // Pins DATABASE-CORE-RECONCILE-28, DATABASE-CORE-RECONCILE-27.
    @Test
    void anExtensionInstalledBeforehandByAnAdministratorLetsALimitedUserReconcile(
            Connection connection) throws SQLException {
        dropExtension(connection);
        createLimitedRole(connection);
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION pg_trgm");
        }
        try (Connection limited = openAsLimitedRole()) {
            TableMeta desired = table(TABLE, SchemaMode.MANAGED, trgmIndex("name"));

            assertThatCode(() ->
                            SchemaReconciler.reconcile(
                                    DIALECT,
                                    limited,
                                    config(SchemaChangesMode.AUTO),
                                    List.of(desired)))
                    .doesNotThrowAnyException();

            assertThat(extensionInstalled(connection)).isTrue();
            assertThat(catalogIndexes(connection, TABLE))
                    .singleElement()
                    .satisfies(
                            index -> assertThat(index.operatorClass()).isEqualTo("gin_trgm_ops"));
        } finally {
            dropLimitedRole(connection);
        }
    }

    // --------------------------------------------------------------------------------------------

    private static @NotNull IndexMeta trgmIndex(@NotNull String column) {
        return new IndexMeta(
                List.of(column), false, "", IndexMethod.GIN, GinOperatorClass.TRGM_OPS);
    }

    private static @NotNull TableMeta table(
            @NotNull String name, @NotNull SchemaMode mode, @NotNull IndexMeta... indexes) {
        return new TableMeta(name, mode, List.of(NAME, BODY), List.of(indexes));
    }

    private static @NotNull KekropDatabaseConfig config(@NotNull SchemaChangesMode mode) {
        return new KekropDatabaseConfig(
                "jdbc:postgresql://unused",
                null,
                null,
                PostgresDialect.NAME,
                "trgm-index-it",
                "",
                1,
                true,
                mode);
    }

    /** Reconciles against {@code desired}, returning every SQL text sent through {@code Statement.execute} or queued by {@code addBatch}. */
    private static @NotNull List<String> reconcile(
            @NotNull Connection connection,
            @NotNull SchemaChangesMode mode,
            @NotNull TableMeta... desired) {
        List<String> executed = new ArrayList<>();
        SchemaReconciler.reconcile(
                DIALECT, recording(connection, executed), config(mode), List.of(desired));
        return executed;
    }

    private static @NotNull List<String> extensionStatements(@NotNull List<String> executed) {
        return executed.stream().filter(sql -> sql.toUpperCase().contains("EXTENSION")).toList();
    }

    private static @NotNull Connection recording(
            @NotNull Connection real, @NotNull List<String> sink) {
        return (Connection)
                Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) -> {
                            Object result = invoke(real, method, args);
                            if (method.getName().equals("createStatement")
                                    && result instanceof Statement statement) {
                                return Proxy.newProxyInstance(
                                        Statement.class.getClassLoader(),
                                        new Class<?>[] {Statement.class},
                                        (statementProxy, statementMethod, statementArgs) -> {
                                            if ((statementMethod.getName().startsWith("execute")
                                                            || statementMethod
                                                                    .getName()
                                                                    .equals("addBatch"))
                                                    && !statementMethod
                                                            .getName()
                                                            .equals("executeQuery")
                                                    && !statementMethod
                                                            .getName()
                                                            .equals("executeBatch")
                                                    && !statementMethod
                                                            .getName()
                                                            .equals("executeLargeBatch")
                                                    && statementArgs != null
                                                    && statementArgs.length > 0
                                                    && statementArgs[0] instanceof String sql) {
                                                sink.add(sql);
                                            }
                                            return invoke(
                                                    statement, statementMethod, statementArgs);
                                        });
                            }
                            return result;
                        });
    }

    private static Object invoke(@NotNull Object target, @NotNull Method method, Object[] args)
            throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static void dropExtension(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP EXTENSION IF EXISTS pg_trgm CASCADE");
        }
        assertThat(extensionInstalled(connection)).as("precondition: pg_trgm dropped").isFalse();
    }

    private static boolean extensionInstalled(@NotNull Connection connection) throws SQLException {
        return queryLong(
                        connection,
                        "SELECT count(*) FROM pg_catalog.pg_extension WHERE extname = 'pg_trgm'")
                > 0;
    }

    private static boolean tableExists(@NotNull Connection connection, @NotNull String table)
            throws SQLException {
        return queryLong(
                        connection,
                        "SELECT count(*) FROM pg_catalog.pg_tables WHERE schemaname = 'public' "
                                + "AND tablename = '"
                                + table
                                + "'")
                > 0;
    }

    private static long queryLong(@NotNull Connection connection, @NotNull String sql)
            throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static @NotNull String explain(@NotNull Connection connection, @NotNull String query)
            throws SQLException {
        StringBuilder plan = new StringBuilder();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("EXPLAIN " + query)) {
            while (rs.next()) {
                plan.append(rs.getString(1)).append('\n');
            }
        }
        return plan.toString();
    }

    /** A login role that may use and create in {@code public} but holds no CREATE privilege on the database. */
    private static void createLimitedRole(@NotNull Connection admin) throws SQLException {
        dropLimitedRole(admin);
        String database;
        try (Statement statement = admin.createStatement();
                ResultSet rs = statement.executeQuery("SELECT current_database()")) {
            rs.next();
            database = rs.getString(1);
        }
        try (Statement statement = admin.createStatement()) {
            statement.execute("CREATE ROLE " + ROLE + " LOGIN PASSWORD '" + ROLE_PASSWORD + "'");
            statement.execute("GRANT CONNECT ON DATABASE \"" + database + "\" TO " + ROLE);
            statement.execute("REVOKE CREATE ON DATABASE \"" + database + "\" FROM " + ROLE);
            statement.execute("GRANT USAGE, CREATE ON SCHEMA public TO " + ROLE);
        }
        try (PreparedStatement check =
                admin.prepareStatement("SELECT has_database_privilege(?, ?, 'CREATE')")) {
            check.setString(1, ROLE);
            check.setString(2, database);
            try (ResultSet rs = check.executeQuery()) {
                rs.next();
                assertThat(rs.getBoolean(1))
                        .as("precondition: the role has no CREATE on the database")
                        .isFalse();
            }
        }
    }

    private static void dropLimitedRole(@NotNull Connection admin) throws SQLException {
        try (Statement statement = admin.createStatement()) {
            statement.execute(
                    "DO $$ BEGIN IF EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = '"
                            + ROLE
                            + "') THEN DROP OWNED BY "
                            + ROLE
                            + "; DROP ROLE "
                            + ROLE
                            + "; END IF; END $$");
        }
    }

    private static @NotNull Connection openAsLimitedRole() throws SQLException {
        return DriverManager.getConnection(
                ItDatabaseSettings.resolve().jdbcUrl(), ROLE, ROLE_PASSWORD);
    }

    private record CatalogIndex(
            @NotNull String name,
            @NotNull String accessMethod,
            @NotNull String operatorClass,
            boolean unique,
            @NotNull String definition) {}

    /** Every non-primary index of {@code table}, read from {@code pg_index}, {@code pg_am}, {@code pg_opclass} and {@code pg_indexes}. */
    private static @NotNull List<CatalogIndex> catalogIndexes(
            @NotNull Connection connection, @NotNull String table) throws SQLException {
        String sql =
                "SELECT c.relname, am.amname, opc.opcname, ix.indisunique, pgi.indexdef "
                        + "FROM pg_catalog.pg_index ix "
                        + "JOIN pg_catalog.pg_class c ON c.oid = ix.indexrelid "
                        + "JOIN pg_catalog.pg_am am ON am.oid = c.relam "
                        + "JOIN pg_catalog.pg_opclass opc ON opc.oid = ix.indclass[0] "
                        + "JOIN pg_catalog.pg_indexes pgi ON pgi.indexname = c.relname AND pgi.tablename = ? "
                        + "WHERE ix.indrelid = ?::regclass AND NOT ix.indisprimary ORDER BY c.relname";
        List<CatalogIndex> indexes = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            statement.setString(2, table);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    indexes.add(
                            new CatalogIndex(
                                    rs.getString("relname"),
                                    rs.getString("amname"),
                                    rs.getString("opcname"),
                                    rs.getBoolean("indisunique"),
                                    rs.getString("indexdef")));
                }
            }
        }
        return indexes;
    }
}
