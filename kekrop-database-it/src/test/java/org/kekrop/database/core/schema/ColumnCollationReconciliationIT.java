package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.it.ColumnCollationSupport;
import org.kekrop.database.it.PostgresItExtension;
import org.kekrop.database.postgres.PostgresDialect;

// Pins DATABASE-COLLATION-1, DATABASE-CORE-COLLATION-1, DATABASE-CORE-COLLATION-2,
// DATABASE-POSTGRES-COLLATION-1, DATABASE-POSTGRES-COLLATION-2, DATABASE-POSTGRES-DDL-5,
// DATABASE-POSTGRES-UNMATCHABLE-10, DATABASE-CORE-RECONCILE-6, DATABASE-CORE-RECONCILE-31,
// DATABASE-ANNOTATION-5.
/**
 * Live-PostgreSQL proof of a declared column collation through {@link SchemaReconciler}: the column is
 * created with its collation and a second run plans nothing, the index of the column carries the column's
 * collation and is read back as matching its model definition, a collation changed in the database out of
 * band is a difference of the column that the schema mode handles (applied in auto mode, refused in strict
 * mode) and leaves the index with the new collation, a column with no declared collation never has its
 * actual collation compared, and an index with a collation foreign to its column is still replaced.
 *
 * <p>The plan is observed by wrapping the real {@link PostgresDialect} in a recording proxy, as {@code
 * UuidColumnReconciliationIT} does, through the package-private {@code reconcile} overload. The
 * declared collation is built through {@link ColumnCollationSupport}.
 */
@ExtendWith(PostgresItExtension.class)
class ColumnCollationReconciliationIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String TABLE = "collation_names";

    private static final String INDEX = TABLE + "_ix_name";

    private static final IndexMeta NAME_INDEX = new IndexMeta(List.of("name"), false, "");

    private static final KekropDatabaseConfig AUTO = config(SchemaChangesMode.AUTO);

    private static final KekropDatabaseConfig STRICT = config(SchemaChangesMode.STRICT);

    @Test
    void reconcileCreatesTheColumnWithItsDeclaredCollationAndASecondRunPlansNothing(
            Connection connection) throws SQLException {
        TableMeta desired = table(declared("ru-x-icu"), List.of());

        List<SchemaOperation> firstRun = reconcile(connection, AUTO, desired);
        List<SchemaOperation> secondRun = reconcile(connection, AUTO, desired);

        assertThat(firstRun)
                .anyMatch(operation -> operation instanceof SchemaOperation.CreateTable);
        assertThat(ColumnCollationSupport.actualColumnCollation(connection, TABLE, "name"))
                .isEqualTo("ru-x-icu");
        assertThat(secondRun)
                .as("a model reconciled once and reconciled again unchanged plans nothing")
                .isEmpty();
    }

    @Test
    void reconcileAddsAColumnWithItsDeclaredCollationToAnExistingTable(Connection connection)
            throws SQLException {
        execute(
                connection,
                "CREATE TABLE " + TABLE + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY)");
        TableMeta desired = table(declared("ru-x-icu"), List.of());

        List<SchemaOperation> firstRun = reconcile(connection, AUTO, desired);
        List<SchemaOperation> secondRun = reconcile(connection, AUTO, desired);

        assertThat(firstRun).anyMatch(operation -> operation instanceof SchemaOperation.AddColumn);
        assertThat(ColumnCollationSupport.actualColumnCollation(connection, TABLE, "name"))
                .isEqualTo("ru-x-icu");
        assertThat(secondRun).isEmpty();
    }

    @Test
    void theColumnIsCreatedWithItsCollationQuotedAsAnIdentifier(Connection connection)
            throws SQLException {
        execute(connection, "CREATE COLLATION \"odd \"\"quoted\"\" name\" FROM \"ru-x-icu\"");
        TableMeta desired = table(declared("odd \"quoted\" name"), List.of());

        reconcile(connection, AUTO, desired);

        assertThat(ColumnCollationSupport.actualColumnCollation(connection, TABLE, "name"))
                .isEqualTo("odd \"quoted\" name");
    }

    @Test
    void theIndexOfTheDeclaredColumnCarriesTheColumnCollationAndIsReportedAsMatching(
            Connection connection) throws SQLException {
        TableMeta desired = table(declared("ru-x-icu"), List.of(NAME_INDEX));

        List<SchemaOperation> firstRun = reconcile(connection, AUTO, desired);
        List<SchemaOperation> secondRun = reconcile(connection, AUTO, desired);

        assertThat(firstRun)
                .anyMatch(operation -> operation instanceof SchemaOperation.CreateIndex);
        assertThat(ColumnCollationSupport.actualIndexCollation(connection, INDEX))
                .isEqualTo("ru-x-icu");
        ActualTable actual = onlyTable(connection);
        assertThat(actual.indexes()).hasSize(1);
        assertThat(actual.indexes().getFirst().definition())
                .as("an index carrying its column's declared collation reports no collation marker")
                .isEqualTo(NAME_INDEX);
        assertThat(secondRun)
                .as("a second open with the same model reports no difference")
                .isEmpty();
    }

    @Test
    void introspectionReadsTheActualCollationOfADeclaredColumn(Connection connection)
            throws SQLException {
        reconcile(connection, AUTO, table(declared("ru-x-icu"), List.of()));

        ActualTable actual = onlyTable(connection);

        AttributeMeta name =
                actual.meta().attributes().stream()
                        .filter(attribute -> attribute.name().equals("name"))
                        .findFirst()
                        .orElseThrow();
        assertThat(ColumnCollationSupport.collationOf(name)).isEqualTo("ru-x-icu");
        assertThat(actual.unmappableColumns()).isEmpty();
    }

    @Test
    void aCollationChangedOutOfBandIsADifferenceAppliedInAutoModeAndTheIndexFollowsIt(
            Connection connection) throws SQLException {
        TableMeta desired = table(declared("ru-x-icu"), List.of(NAME_INDEX));
        reconcile(connection, AUTO, desired);
        execute(
                connection,
                "ALTER TABLE " + TABLE + " ALTER COLUMN name TYPE varchar(50) COLLATE \"C\"");

        List<SchemaOperation> repair = reconcile(connection, AUTO, desired);
        List<SchemaOperation> afterwards = reconcile(connection, AUTO, desired);

        assertThat(repair)
                .as("a column whose actual collation differs from the declared one is a difference")
                .isNotEmpty();
        assertThat(ColumnCollationSupport.actualColumnCollation(connection, TABLE, "name"))
                .isEqualTo("ru-x-icu");
        assertThat(ColumnCollationSupport.actualIndexCollation(connection, INDEX))
                .as("applying the difference leaves the column's index with the new collation")
                .isEqualTo("ru-x-icu");
        assertThat(afterwards).isEmpty();
    }

    @Test
    void aCollationChangedOutOfBandIsAppliedInStrictModeLikeALengthChangeAndTheIndexFollowsIt(
            Connection connection) throws SQLException {
        TableMeta desired = table(declared("ru-x-icu"), List.of(NAME_INDEX));
        reconcile(connection, AUTO, desired);
        execute(
                connection,
                "ALTER TABLE " + TABLE + " ALTER COLUMN name TYPE varchar(50) COLLATE \"C\"");

        SchemaReconciler.reconcile(DIALECT, connection, STRICT, List.of(desired));

        assertThat(ColumnCollationSupport.actualColumnCollation(connection, TABLE, "name"))
                .isEqualTo("ru-x-icu");
        assertThat(ColumnCollationSupport.actualIndexCollation(connection, INDEX))
                .isEqualTo("ru-x-icu");
        assertThat(reconcile(connection, STRICT, desired)).isEmpty();
    }

    @Test
    void aColumnWithNoDeclaredCollationNeverHasItsActualCollationCompared(Connection connection)
            throws SQLException {
        TableMeta desired = table(declared(null), List.of(NAME_INDEX));
        reconcile(connection, AUTO, desired);
        execute(
                connection,
                "ALTER TABLE " + TABLE + " ALTER COLUMN name TYPE varchar(50) COLLATE \"C\"");

        List<SchemaOperation> plan = reconcile(connection, AUTO, desired);

        assertThat(plan).isEmpty();
        assertThat(ColumnCollationSupport.actualColumnCollation(connection, TABLE, "name"))
                .isEqualTo("C");
    }

    @Test
    void anIndexWithACollationForeignToItsDeclaredColumnIsReplacedByTheMatchingOne(
            Connection connection) throws SQLException {
        TableMeta withoutIndex = table(declared("ru-x-icu"), List.of());
        reconcile(connection, AUTO, withoutIndex);
        execute(connection, "CREATE INDEX " + INDEX + " ON " + TABLE + " (name COLLATE \"C\")");
        TableMeta desired = table(declared("ru-x-icu"), List.of(NAME_INDEX));

        List<SchemaOperation> plan = reconcile(connection, AUTO, desired);
        List<SchemaOperation> afterwards = reconcile(connection, AUTO, desired);

        assertThat(plan)
                .anyMatch(operation -> operation instanceof SchemaOperation.DropIndex)
                .anyMatch(operation -> operation instanceof SchemaOperation.CreateIndex);
        assertThat(ColumnCollationSupport.actualIndexCollation(connection, INDEX))
                .isEqualTo("ru-x-icu");
        assertThat(afterwards).isEmpty();
    }

    private static @NotNull AttributeMeta declared(@Nullable String collation) {
        return ColumnCollationSupport.stringColumn("name", 50, collation);
    }

    private static @NotNull TableMeta table(
            @NotNull AttributeMeta name, @NotNull List<IndexMeta> indexes) {
        return new TableMeta(TABLE, SchemaMode.MANAGED, List.of(name), indexes);
    }

    private static @NotNull KekropDatabaseConfig config(@NotNull SchemaChangesMode mode) {
        return new KekropDatabaseConfig(
                "jdbc:postgresql://unused",
                null,
                null,
                PostgresDialect.NAME,
                "collation-reconcile-" + mode.name().toLowerCase() + "-it",
                "",
                1,
                true,
                mode);
    }

    private static void execute(@NotNull Connection connection, @NotNull String sql)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static @NotNull ActualTable onlyTable(@NotNull Connection connection)
            throws SQLException {
        return DIALECT.introspect(connection, "").stream()
                .filter(actual -> actual.physicalName().equals(TABLE))
                .findFirst()
                .orElseThrow(() -> new AssertionError("introspection did not report " + TABLE));
    }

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
}
