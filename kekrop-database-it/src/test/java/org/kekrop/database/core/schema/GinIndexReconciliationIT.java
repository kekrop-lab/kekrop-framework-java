package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.dialect.Dialect;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.it.PostgresItExtension;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-PostgreSQL proof of the GIN index method end to end through {@link SchemaReconciler}: the model's GIN
 * index is created with the right access method and operator class (read back from {@code pg_indexes},
 * {@code pg_am} and {@code pg_opclass}), an unchanged index plans nothing on the next run, a switch of the
 * operator class or of the method plans exactly one {@link SchemaOperation.DropIndex} and one {@link
 * SchemaOperation.CreateIndex}, and an existing plain B-tree index still plans nothing.
 *
 * <p>The plan is observed by wrapping the real {@link PostgresDialect} in a recording proxy: every {@link
 * SchemaOperation} the reconciler asks the dialect to render is one planned operation. Same package/seam
 * precedent as {@code SchemaReconcilerStrictModeIT}: the package-private {@code reconcile(Dialect, Connection,
 * KekropDatabaseConfig, List)} overload, so no process-wide registry is touched.
 */
@ExtendWith(PostgresItExtension.class)
class GinIndexReconciliationIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String TABLE = "gin_docs";

    private static final AttributeMeta DOC =
            new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, false, null);

    private static final AttributeMeta NAME =
            new AttributeMeta("name", ColumnType.STRING, 50, -1, -1, false, null);

    private static final KekropDatabaseConfig CONFIG =
            new KekropDatabaseConfig(
                    "jdbc:postgresql://unused",
                    null,
                    null,
                    PostgresDialect.NAME,
                    "gin-index-it",
                    "",
                    1,
                    true,
                    SchemaChangesMode.AUTO);

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-POSTGRES-DDL-23, DATABASE-POSTGRES-INTROSPECT-18.
    @Test
    void reconcileCreatesAGinIndexWithTheDefaultOperatorClassAndASecondRunPlansNothing(
            Connection connection) throws SQLException {
        TableMeta desired = tableWith(ginIndex(GinOperatorClass.JSONB_OPS, ""));

        List<SchemaOperation> firstRun = reconcile(connection, desired);

        assertThat(firstRun)
                .anyMatch(operation -> operation instanceof SchemaOperation.CreateIndex);
        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst().accessMethod()).isEqualTo("gin");
        assertThat(indexes.getFirst().operatorClass()).isEqualTo("jsonb_ops");
        assertThat(indexes.getFirst().unique()).isFalse();
        assertThat(indexes.getFirst().definition()).contains("USING gin");
        assertThat(reconcile(connection, desired))
                .as("an unchanged GIN index is a no-op on the next reconciliation")
                .isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-POSTGRES-DDL-23, DATABASE-POSTGRES-INTROSPECT-18.
    @Test
    void reconcileCreatesAGinIndexWithJsonbPathOpsAndASecondRunPlansNothing(Connection connection)
            throws SQLException {
        TableMeta desired = tableWith(ginIndex(GinOperatorClass.JSONB_PATH_OPS, ""));

        reconcile(connection, desired);

        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst().accessMethod()).isEqualTo("gin");
        assertThat(indexes.getFirst().operatorClass()).isEqualTo("jsonb_path_ops");
        assertThat(indexes.getFirst().definition())
                .contains("USING gin")
                .contains("jsonb_path_ops");
        assertThat(reconcile(connection, desired))
                .as("an unchanged jsonb_path_ops GIN index is a no-op on the next reconciliation")
                .isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-POSTGRES-DDL-23, DATABASE-POSTGRES-INTROSPECT-18.
    @Test
    void reconcileCreatesAPartialGinIndexAndASecondRunPlansNothing(Connection connection)
            throws SQLException {
        TableMeta desired =
                tableWith(ginIndex(GinOperatorClass.JSONB_PATH_OPS, "name IS NOT NULL"));

        reconcile(connection, desired);

        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst().accessMethod()).isEqualTo("gin");
        assertThat(indexes.getFirst().operatorClass()).isEqualTo("jsonb_path_ops");
        assertThat(indexes.getFirst().definition()).contains("WHERE");
        assertThat(reconcile(connection, desired))
                .as("the partial GIN index converges: the authored predicate round-trips")
                .isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-ANNOTATION-14, DATABASE-POSTGRES-INTROSPECT-18.
    @Test
    void switchingTheOperatorClassPlansExactlyOneDropAndOneCreate(Connection connection)
            throws SQLException {
        reconcile(connection, tableWith(ginIndex(GinOperatorClass.JSONB_OPS, "")));
        String oldName = catalogIndexes(connection).getFirst().name();
        TableMeta switched = tableWith(ginIndex(GinOperatorClass.JSONB_PATH_OPS, ""));

        List<SchemaOperation> plan = reconcile(connection, switched);

        assertThat(plan).hasSize(2);
        assertThat(plan)
                .filteredOn(operation -> operation instanceof SchemaOperation.DropIndex)
                .extracting(operation -> ((SchemaOperation.DropIndex) operation).indexName())
                .containsExactly(oldName);
        assertThat(plan)
                .filteredOn(operation -> operation instanceof SchemaOperation.CreateIndex)
                .extracting(operation -> ((SchemaOperation.CreateIndex) operation).index())
                .containsExactly(ginIndex(GinOperatorClass.JSONB_PATH_OPS, ""));
        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst().operatorClass()).isEqualTo("jsonb_path_ops");
        assertThat(reconcile(connection, switched)).as("converged after the switch").isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-ANNOTATION-14.
    @Test
    void switchingFromAPlainBtreeToGinPlansExactlyOneDropAndOneCreate(Connection connection)
            throws SQLException {
        reconcile(connection, tableWith(new IndexMeta(List.of("doc"), false, "")));
        assertThat(catalogIndexes(connection).getFirst().accessMethod()).isEqualTo("btree");

        List<SchemaOperation> plan =
                reconcile(connection, tableWith(ginIndex(GinOperatorClass.JSONB_OPS, "")));

        assertThat(plan).hasSize(2);
        assertThat(plan.get(0)).isInstanceOf(SchemaOperation.DropIndex.class);
        assertThat(plan.get(1)).isInstanceOf(SchemaOperation.CreateIndex.class);
        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst().accessMethod()).isEqualTo("gin");
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-18, DATABASE-CORE-RECONCILE-6.
    @Test
    void anExistingHandMadeGinIndexOfEitherOperatorClassMatchesTheModelByDefinition(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "doc jsonb, name varchar(50))");
            statement.execute("CREATE INDEX hand_made_default ON " + TABLE + " USING gin (doc)");
        }
        TableMeta desired = tableWith(ginIndex(GinOperatorClass.JSONB_OPS, ""));

        assertThat(reconcile(connection, desired))
                .as("a hand-made GIN index under any name equals the model definition")
                .isEmpty();

        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP INDEX hand_made_default");
            statement.execute(
                    "CREATE INDEX hand_made_path ON " + TABLE + " USING gin (doc jsonb_path_ops)");
        }
        assertThat(reconcile(connection, tableWith(ginIndex(GinOperatorClass.JSONB_PATH_OPS, ""))))
                .as("a hand-made jsonb_path_ops index equals the model definition")
                .isEmpty();
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-18, DATABASE-CORE-RECONCILE-6.
    @Test
    void anExistingPlainBtreeIndexStillPlansNothing(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "doc jsonb, name varchar(50))");
            statement.execute("CREATE INDEX hand_made_btree ON " + TABLE + " (name)");
        }

        assertThat(reconcile(connection, tableWith(new IndexMeta(List.of("name"), false, ""))))
                .as(
                        "a plain B-tree index and a model @Index with neither method nor operator class match")
                .isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-POSTGRES-NAMING-13, DATABASE-POSTGRES-DDL-13.
    @Test
    void aPlainBtreeIndexIsCreatedAsBeforeAndASecondRunPlansNothing(Connection connection)
            throws SQLException {
        TableMeta desired = tableWith(new IndexMeta(List.of("name"), false, ""));

        reconcile(connection, desired);

        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst().name()).isEqualTo(TABLE + "_ix_name");
        assertThat(indexes.getFirst().accessMethod()).isEqualTo("btree");
        assertThat(reconcile(connection, desired)).isEmpty();
    }

    // Pins DATABASE-POSTGRES-NAMING-13.
    @Test
    void aGinAndABtreeIndexOverTheSameColumnCoexistWithoutANameCollision(Connection connection)
            throws SQLException {
        TableMeta desired =
                new TableMeta(
                        TABLE,
                        SchemaMode.MANAGED,
                        List.of(DOC, NAME),
                        List.of(
                                new IndexMeta(List.of("doc"), false, ""),
                                ginIndex(GinOperatorClass.JSONB_OPS, ""),
                                ginIndex(GinOperatorClass.JSONB_PATH_OPS, "")));

        reconcile(connection, desired);

        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(3);
        assertThat(indexes).extracting(CatalogIndex::name).doesNotHaveDuplicates();
        assertThat(indexes)
                .extracting(index -> index.accessMethod() + "/" + index.operatorClass())
                .containsExactlyInAnyOrder(
                        "btree/jsonb_ops", "gin/jsonb_ops", "gin/jsonb_path_ops");
        assertThat(reconcile(connection, desired)).isEmpty();
    }

    // --------------------------------------------------------------------------------------------

    private static @NotNull IndexMeta ginIndex(
            @NotNull GinOperatorClass operatorClass, @NotNull String where) {
        return new IndexMeta(List.of("doc"), false, where, IndexMethod.GIN, operatorClass);
    }

    private static @NotNull TableMeta tableWith(@NotNull IndexMeta index) {
        return new TableMeta(TABLE, SchemaMode.MANAGED, List.of(DOC, NAME), List.of(index));
    }

    /** Reconciles against {@code desired}, returning every operation the reconciler asked the dialect to render. */
    private static @NotNull List<SchemaOperation> reconcile(
            @NotNull Connection connection, @NotNull TableMeta desired) {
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

        SchemaReconciler.reconcile(recording, connection, CONFIG, List.of(desired));
        return planned;
    }

    private record CatalogIndex(
            @NotNull String name,
            @NotNull String accessMethod,
            @NotNull String operatorClass,
            boolean unique,
            @NotNull String definition) {}

    /** Every non-primary index of {@link #TABLE}, read from {@code pg_index}, {@code pg_am}, {@code pg_opclass} and {@code pg_indexes}. */
    private static @NotNull List<CatalogIndex> catalogIndexes(@NotNull Connection connection)
            throws SQLException {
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
            statement.setString(1, TABLE);
            statement.setString(2, TABLE);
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
