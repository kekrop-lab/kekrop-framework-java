package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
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
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.it.PostgresItExtension;
import org.kekrop.database.postgres.PostgresDialect;

// Pins DATABASE-CORE-RECONCILE-29, DATABASE-POSTGRES-TYPES-1, DATABASE-POSTGRES-INTROSPECT-6,
// DATABASE-POSTGRES-INTROSPECT-7, DATABASE-HANDLER-INDEXES-18, DATABASE-CORE-STRICT-2.
/**
 * Live-PostgreSQL proof of {@link ColumnType#UUID} through {@link SchemaReconciler}: reconciliation creates
 * a native {@code uuid} column (read back from {@code format_type}) and a second run plans nothing,
 * introspection reports a physical {@code uuid} column as {@code UUID} and never as unmappable, a plain
 * and a unique B-tree index over a {@code UUID} column are created and converge, and a change of an
 * existing column from or to {@code UUID} is an ordinary type mismatch: a drop and a re-add in auto mode,
 * a refusal with every row intact in strict mode, and no automatic cast.
 *
 * <p>The plan is observed by wrapping the real {@link PostgresDialect} in a recording proxy, as {@code
 * GinIndexReconciliationIT} does, through the package-private {@code reconcile} overload.
 */
@ExtendWith(PostgresItExtension.class)
class UuidColumnReconciliationIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String TABLE = "uuid_refs";

    private static final AttributeMeta TOKEN =
            new AttributeMeta("token", ColumnType.UUID, -1, -1, -1, false, null);

    private static final AttributeMeta OWNER =
            new AttributeMeta("owner", ColumnType.UUID, -1, -1, -1, true, null);

    private static final KekropDatabaseConfig AUTO =
            new KekropDatabaseConfig(
                    "jdbc:postgresql://unused",
                    null,
                    null,
                    PostgresDialect.NAME,
                    "uuid-reconcile-it",
                    "",
                    1,
                    true,
                    SchemaChangesMode.AUTO);

    private static final KekropDatabaseConfig STRICT =
            new KekropDatabaseConfig(
                    "jdbc:postgresql://unused",
                    null,
                    null,
                    PostgresDialect.NAME,
                    "uuid-reconcile-strict-it",
                    "",
                    1,
                    true,
                    SchemaChangesMode.STRICT);

    @Test
    void reconcileCreatesTheUuidColumnsAsTheNativeTypeAndASecondRunPlansNothing(
            Connection connection) throws SQLException {
        TableMeta desired =
                new TableMeta(TABLE, SchemaMode.MANAGED, List.of(TOKEN, OWNER), List.of());

        List<SchemaOperation> firstRun = reconcile(connection, AUTO, desired);
        List<SchemaOperation> secondRun = reconcile(connection, AUTO, desired);

        assertThat(firstRun)
                .anyMatch(operation -> operation instanceof SchemaOperation.CreateTable);
        assertThat(physicalType(connection, "token")).isEqualTo("uuid");
        assertThat(physicalType(connection, "owner")).isEqualTo("uuid");
        assertThat(isNotNull(connection, "token")).isFalse();
        assertThat(isNotNull(connection, "owner")).isTrue();
        assertThat(secondRun)
                .as("a model reconciled once and reconciled again unchanged plans nothing")
                .isEmpty();
    }

    @Test
    void reconcileAddsAUuidColumnToAnExistingTableAndASecondRunPlansNothing(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY)");
        }
        TableMeta desired = new TableMeta(TABLE, SchemaMode.MANAGED, List.of(TOKEN), List.of());

        List<SchemaOperation> firstRun = reconcile(connection, AUTO, desired);
        List<SchemaOperation> secondRun = reconcile(connection, AUTO, desired);

        assertThat(firstRun).containsExactly(new SchemaOperation.AddColumn(TABLE, TOKEN));
        assertThat(physicalType(connection, "token")).isEqualTo("uuid");
        assertThat(secondRun).isEmpty();
    }

    @Test
    void introspectionReportsAPhysicalUuidColumnAsUuidAndNeverAsUnmappable(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "token uuid, owner uuid NOT NULL)");
        }

        ActualTable table =
                DIALECT.introspect(connection, "").stream()
                        .filter(actual -> actual.physicalName().equals(TABLE))
                        .findFirst()
                        .orElseThrow(
                                () -> new AssertionError("introspection did not report " + TABLE));

        assertThat(table.unmappableColumns()).isEmpty();
        assertThat(table.meta().attributes()).containsExactlyInAnyOrder(TOKEN, OWNER);
    }

    @Test
    void aPlainAndAUniqueBtreeIndexOverUuidColumnsAreCreatedAndASecondRunPlansNothing(
            Connection connection) throws SQLException {
        TableMeta desired =
                new TableMeta(
                        TABLE,
                        SchemaMode.MANAGED,
                        List.of(TOKEN, OWNER),
                        List.of(
                                new IndexMeta(List.of("token"), false, ""),
                                new IndexMeta(List.of("owner"), true, "")));

        List<SchemaOperation> firstRun = reconcile(connection, AUTO, desired);
        List<CatalogIndex> afterFirstRun = catalogIndexes(connection);
        List<SchemaOperation> secondRun = reconcile(connection, AUTO, desired);

        assertThat(firstRun)
                .filteredOn(operation -> operation instanceof SchemaOperation.CreateIndex)
                .hasSize(2);
        assertThat(afterFirstRun).extracting(CatalogIndex::accessMethod).containsOnly("btree");
        assertThat(afterFirstRun)
                .extracting(CatalogIndex::unique)
                .containsExactlyInAnyOrder(false, true);
        assertThat(afterFirstRun)
                .extracting(CatalogIndex::definition)
                .anyMatch(definition -> definition.contains("(token)"))
                .anyMatch(definition -> definition.contains("(owner)"));
        assertThat(secondRun)
                .as("unchanged UUID indexes plan nothing on the next reconciliation")
                .isEmpty();
        assertThat(catalogIndexes(connection)).isEqualTo(afterFirstRun);
    }

    @Test
    void aTextToUuidChangeIsADropAndReAddInAutoModeWithNoCast(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "token text)");
        }
        TableMeta desired = new TableMeta(TABLE, SchemaMode.MANAGED, List.of(TOKEN), List.of());

        List<SchemaOperation> plan = reconcile(connection, AUTO, desired);

        assertThat(plan)
                .containsExactly(
                        new SchemaOperation.DropColumn(TABLE, "token"),
                        new SchemaOperation.AddColumn(TABLE, TOKEN));
        assertThat(physicalType(connection, "token")).isEqualTo("uuid");
    }

    @Test
    void aTextToUuidChangeOnAPopulatedTableFailsInStrictModeWithEveryRowIntact(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "token text)");
            statement.execute(
                    "INSERT INTO "
                            + TABLE
                            + " (token) VALUES ('11111111-1111-4111-8111-111111111111'), ('not a uuid')");
        }
        TableMeta desired = new TableMeta(TABLE, SchemaMode.MANAGED, List.of(TOKEN), List.of());

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(DIALECT, connection, STRICT, List.of(desired)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("strict")
                .hasMessageContaining("token");

        List<String> tokens = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs =
                        statement.executeQuery("SELECT token FROM " + TABLE + " ORDER BY id")) {
            while (rs.next()) {
                tokens.add(rs.getString("token"));
            }
        }
        assertThat(tokens)
                .as("no automatic conversion: the refused plan executed nothing")
                .containsExactly("11111111-1111-4111-8111-111111111111", "not a uuid");
    }

    @Test
    void aUuidToTextChangeOnAPopulatedTableFailsInStrictModeWithEveryRowIntact(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "token uuid)");
            statement.execute(
                    "INSERT INTO "
                            + TABLE
                            + " (token) VALUES ('11111111-1111-4111-8111-111111111111')");
        }
        AttributeMeta asText = new AttributeMeta("token", ColumnType.TEXT, -1, -1, -1, false, null);
        TableMeta desired = new TableMeta(TABLE, SchemaMode.MANAGED, List.of(asText), List.of());

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(DIALECT, connection, STRICT, List.of(desired)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("strict")
                .hasMessageContaining("token");

        assertThat(physicalType(connection, "token")).isEqualTo("uuid");
    }

    // ---- helpers ----

    private static @NotNull List<SchemaOperation> reconcile(
            @NotNull Connection connection,
            @NotNull KekropDatabaseConfig config,
            @NotNull TableMeta desired) {
        List<SchemaOperation> planned = new ArrayList<>();
        Dialect recording =
                (Dialect)
                        Proxy.newProxyInstance(
                                Dialect.class.getClassLoader(),
                                new Class<?>[] {Dialect.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("ddl")) {
                                        planned.add((SchemaOperation) args[0]);
                                    }
                                    try {
                                        return method.invoke(DIALECT, args);
                                    } catch (InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                });

        SchemaReconciler.reconcile(recording, connection, config, List.of(desired));
        return planned;
    }

    private static @NotNull String physicalType(
            @NotNull Connection connection, @NotNull String column) throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT format_type(atttypid, atttypmod) FROM pg_attribute "
                                + "WHERE attrelid = ?::regclass AND attname = ?")) {
            statement.setString(1, TABLE);
            statement.setString(2, column);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).as("column " + column + " must exist").isTrue();
                return rs.getString(1);
            }
        }
    }

    private static boolean isNotNull(@NotNull Connection connection, @NotNull String column)
            throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT attnotnull FROM pg_attribute WHERE attrelid = ?::regclass AND attname = ?")) {
            statement.setString(1, TABLE);
            statement.setString(2, column);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).as("column " + column + " must exist").isTrue();
                return rs.getBoolean(1);
            }
        }
    }

    private record CatalogIndex(
            @NotNull String name,
            @NotNull String accessMethod,
            boolean unique,
            @NotNull String definition) {}

    /** Every non-primary index of {@link #TABLE}, read from {@code pg_index}, {@code pg_am} and {@code pg_indexes}. */
    private static @NotNull List<CatalogIndex> catalogIndexes(@NotNull Connection connection)
            throws SQLException {
        String sql =
                "SELECT c.relname, am.amname, ix.indisunique, pgi.indexdef "
                        + "FROM pg_catalog.pg_index ix "
                        + "JOIN pg_catalog.pg_class c ON c.oid = ix.indexrelid "
                        + "JOIN pg_catalog.pg_am am ON am.oid = c.relam "
                        + "JOIN pg_catalog.pg_indexes pgi ON pgi.indexname = c.relname AND pgi.tablename = ? "
                        + "WHERE ix.indrelid = ?::regclass AND NOT ix.indisprimary ORDER BY c.relname";
        List<CatalogIndex> indexes = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, TABLE);
            statement.setString(2, TABLE);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    indexes.add(
                            new CatalogIndex(
                                    rs.getString("relname"),
                                    rs.getString("amname"),
                                    rs.getBoolean("indisunique"),
                                    rs.getString("indexdef")));
                }
            }
        }
        return indexes;
    }
}
