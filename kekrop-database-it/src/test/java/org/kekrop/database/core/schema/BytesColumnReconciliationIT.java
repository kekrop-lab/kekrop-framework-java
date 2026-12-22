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
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.it.PostgresItExtension;
import org.kekrop.database.postgres.PostgresDialect;

// Pins DATABASE-CORE-RECONCILE-30, DATABASE-POSTGRES-TYPES-1, DATABASE-POSTGRES-INTROSPECT-6,
// DATABASE-POSTGRES-INTROSPECT-7, DATABASE-CORE-STRICT-2, DATABASE-TYPE-22.
/**
 * Live-PostgreSQL proof of {@link ColumnType#BYTES} through {@link SchemaReconciler}: reconciliation
 * creates a {@code bytea} column (read back from {@code format_type}), with or without a declared size
 * limit, and a second run plans nothing; introspection reports a physical {@code bytea} column as {@code
 * BYTES} with no length and never as unmappable; adding, changing or removing the declared limit plans no
 * operation; a nullability difference is handled as for every other type; and a change of an existing
 * column from or to {@code BYTES} is an ordinary type mismatch: a drop and a re-add in auto mode, a
 * refusal with every row intact in strict mode, and no automatic cast.
 *
 * <p>The plan is observed by wrapping the real {@link PostgresDialect} in a recording proxy, as {@code
 * UuidColumnReconciliationIT} does, through the package-private {@code reconcile} overload.
 */
@ExtendWith(PostgresItExtension.class)
class BytesColumnReconciliationIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String TABLE = "bytes_refs";

    private static final AttributeMeta PLAIN =
            new AttributeMeta("plain", ColumnType.BYTES, -1, -1, -1, false, null);

    private static final AttributeMeta LIMITED =
            new AttributeMeta("limited", ColumnType.BYTES, 1024, -1, -1, true, null);

    /** What introspection reports for {@link #LIMITED}: the same column without the framework-side limit. */
    private static final AttributeMeta LIMITED_AS_INTROSPECTED =
            new AttributeMeta("limited", ColumnType.BYTES, -1, -1, -1, true, null);

    private static final KekropDatabaseConfig AUTO =
            new KekropDatabaseConfig(
                    "jdbc:postgresql://unused",
                    null,
                    null,
                    PostgresDialect.NAME,
                    "bytes-reconcile-it",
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
                    "bytes-reconcile-strict-it",
                    "",
                    1,
                    true,
                    SchemaChangesMode.STRICT);

    @Test
    void reconcileCreatesTheBytesColumnsAsByteaAndASecondRunPlansNothing(Connection connection)
            throws SQLException {
        TableMeta desired =
                new TableMeta(TABLE, SchemaMode.MANAGED, List.of(PLAIN, LIMITED), List.of());

        List<SchemaOperation> firstRun = reconcile(connection, AUTO, desired);
        List<SchemaOperation> secondRun = reconcile(connection, AUTO, desired);

        assertThat(firstRun)
                .anyMatch(operation -> operation instanceof SchemaOperation.CreateTable);
        assertThat(physicalType(connection, "plain")).isEqualTo("bytea");
        assertThat(physicalType(connection, "limited"))
                .as("the size limit renders no DDL")
                .isEqualTo("bytea");
        assertThat(isNotNull(connection, "plain")).isFalse();
        assertThat(isNotNull(connection, "limited")).isTrue();
        assertThat(secondRun)
                .as("a model reconciled once and reconciled again unchanged plans nothing")
                .isEmpty();
    }

    @Test
    void reconcileAddsABytesColumnToAnExistingTableAndASecondRunPlansNothing(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY)");
        }
        TableMeta desired = new TableMeta(TABLE, SchemaMode.MANAGED, List.of(PLAIN), List.of());

        List<SchemaOperation> firstRun = reconcile(connection, AUTO, desired);
        List<SchemaOperation> secondRun = reconcile(connection, AUTO, desired);

        assertThat(firstRun).containsExactly(new SchemaOperation.AddColumn(TABLE, PLAIN));
        assertThat(physicalType(connection, "plain")).isEqualTo("bytea");
        assertThat(secondRun).isEmpty();
    }

    @Test
    void introspectionReportsAPhysicalByteaColumnAsBytesWithNoLengthAndNeverAsUnmappable(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "plain bytea, limited bytea NOT NULL)");
        }

        ActualTable table =
                DIALECT.introspect(connection, "").stream()
                        .filter(actual -> actual.physicalName().equals(TABLE))
                        .findFirst()
                        .orElseThrow(
                                () -> new AssertionError("introspection did not report " + TABLE));

        assertThat(table.unmappableColumns()).isEmpty();
        assertThat(table.meta().attributes())
                .containsExactlyInAnyOrder(PLAIN, LIMITED_AS_INTROSPECTED);
    }

    @Test
    void addingChangingAndRemovingTheDeclaredLimitPlansNothing(Connection connection)
            throws SQLException {
        AttributeMeta unlimited =
                new AttributeMeta("limited", ColumnType.BYTES, -1, -1, -1, true, null);
        AttributeMeta larger =
                new AttributeMeta("limited", ColumnType.BYTES, 4096, -1, -1, true, null);
        reconcile(
                connection,
                AUTO,
                new TableMeta(TABLE, SchemaMode.MANAGED, List.of(LIMITED), List.of()));

        List<SchemaOperation> changed =
                reconcile(
                        connection,
                        AUTO,
                        new TableMeta(TABLE, SchemaMode.MANAGED, List.of(larger), List.of()));
        List<SchemaOperation> removed =
                reconcile(
                        connection,
                        AUTO,
                        new TableMeta(TABLE, SchemaMode.MANAGED, List.of(unlimited), List.of()));
        List<SchemaOperation> added =
                reconcile(
                        connection,
                        AUTO,
                        new TableMeta(TABLE, SchemaMode.MANAGED, List.of(LIMITED), List.of()));

        assertThat(changed).as("a changed limit").isEmpty();
        assertThat(removed).as("a removed limit").isEmpty();
        assertThat(added).as("an added limit").isEmpty();
    }

    @Test
    void aNullabilityDifferenceIsHandledAsForEveryOtherType(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "limited bytea)");
        }
        TableMeta desired = new TableMeta(TABLE, SchemaMode.MANAGED, List.of(LIMITED), List.of());

        List<SchemaOperation> plan = reconcile(connection, AUTO, desired);

        assertThat(plan)
                .containsExactly(new SchemaOperation.AlterColumnNotNull(TABLE, "limited", true));
        assertThat(isNotNull(connection, "limited")).isTrue();
    }

    @Test
    void aTextToBytesChangeIsADropAndReAddInAutoModeWithNoCast(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "plain text)");
        }
        TableMeta desired = new TableMeta(TABLE, SchemaMode.MANAGED, List.of(PLAIN), List.of());

        List<SchemaOperation> plan = reconcile(connection, AUTO, desired);

        assertThat(plan)
                .containsExactly(
                        new SchemaOperation.DropColumn(TABLE, "plain"),
                        new SchemaOperation.AddColumn(TABLE, PLAIN));
        assertThat(physicalType(connection, "plain")).isEqualTo("bytea");
    }

    @Test
    void aTextToBytesChangeOnAPopulatedTableFailsInStrictModeWithEveryRowIntact(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "plain text)");
            statement.execute("INSERT INTO " + TABLE + " (plain) VALUES ('first'), ('second')");
        }
        TableMeta desired = new TableMeta(TABLE, SchemaMode.MANAGED, List.of(PLAIN), List.of());

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(DIALECT, connection, STRICT, List.of(desired)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("strict")
                .hasMessageContaining("plain");

        List<String> values = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs =
                        statement.executeQuery("SELECT plain FROM " + TABLE + " ORDER BY id")) {
            while (rs.next()) {
                values.add(rs.getString("plain"));
            }
        }
        assertThat(values)
                .as("no automatic conversion: the refused plan executed nothing")
                .containsExactly("first", "second");
    }

    @Test
    void aBytesToTextChangeOnAPopulatedTableFailsInStrictModeWithEveryRowIntact(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "plain bytea)");
            statement.execute("INSERT INTO " + TABLE + " (plain) VALUES ('\\x0102'::bytea)");
        }
        AttributeMeta asText = new AttributeMeta("plain", ColumnType.TEXT, -1, -1, -1, false, null);
        TableMeta desired = new TableMeta(TABLE, SchemaMode.MANAGED, List.of(asText), List.of());

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(DIALECT, connection, STRICT, List.of(desired)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("strict")
                .hasMessageContaining("plain");

        assertThat(physicalType(connection, "plain")).isEqualTo("bytea");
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
}
