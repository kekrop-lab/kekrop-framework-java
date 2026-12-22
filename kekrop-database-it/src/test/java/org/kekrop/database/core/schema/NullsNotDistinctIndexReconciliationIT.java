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
 * Live-PostgreSQL proof of the {@code nullsNotDistinct} flag of a unique B-tree index end to end through
 * {@link SchemaReconciler}: the index is created with {@code pg_index.indnullsnotdistinct = true}, an
 * unchanged flagged index (with and without a {@code where} predicate) plans nothing on the next run, flipping
 * the flag in either direction plans exactly one {@link SchemaOperation.DropIndex} and one {@link
 * SchemaOperation.CreateIndex}, the flagged and the plain unique index over the same column coexist under
 * different names, and an existing plain unique index still plans nothing.
 *
 * <p>The plan is observed through a recording proxy over the real {@link PostgresDialect}, the seam of
 * {@code GinIndexReconciliationIT}.
 */
@ExtendWith(PostgresItExtension.class)
class NullsNotDistinctIndexReconciliationIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static final String TABLE = "nnd_users";

    private static final AttributeMeta EMAIL =
            new AttributeMeta("email", ColumnType.STRING, 100, -1, -1, false, null);

    private static final AttributeMeta TENANT =
            new AttributeMeta("tenant", ColumnType.STRING, 50, -1, -1, false, null);

    private static final KekropDatabaseConfig CONFIG =
            new KekropDatabaseConfig(
                    "jdbc:postgresql://unused",
                    null,
                    null,
                    PostgresDialect.NAME,
                    "nnd-index-it",
                    "",
                    1,
                    true,
                    SchemaChangesMode.AUTO);

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-POSTGRES-DDL-13, DATABASE-POSTGRES-UNMATCHABLE-6,
    // DATABASE-POSTGRES-INTROSPECT-12.
    @Test
    void reconcileCreatesTheFlaggedUniqueIndexAndASecondRunPlansNothing(Connection connection)
            throws SQLException {
        TableMeta desired = tableWith(flagged("email", ""));

        List<SchemaOperation> firstRun = reconcile(connection, desired);

        assertThat(firstRun)
                .anyMatch(operation -> operation instanceof SchemaOperation.CreateIndex);
        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst().unique()).isTrue();
        assertThat(indexes.getFirst().nullsNotDistinct()).isTrue();
        assertThat(indexes.getFirst().definition()).contains("NULLS NOT DISTINCT");
        assertThat(reconcile(connection, desired))
                .as("an unchanged flagged index equals its model definition and is a no-op")
                .isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-POSTGRES-DDL-14, DATABASE-POSTGRES-UNMATCHABLE-6.
    @Test
    void reconcileCreatesAPartialFlaggedUniqueIndexAndASecondRunPlansNothing(Connection connection)
            throws SQLException {
        TableMeta desired = tableWith(flagged("email", "tenant IS NOT NULL"));

        reconcile(connection, desired);

        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst().nullsNotDistinct()).isTrue();
        assertThat(indexes.getFirst().definition())
                .contains("NULLS NOT DISTINCT")
                .contains("WHERE");
        assertThat(reconcile(connection, desired))
                .as(
                        "the partial flagged index converges: the flag and the authored predicate round-trip")
                .isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-ANNOTATION-14, DATABASE-POSTGRES-INTROSPECT-12.
    @Test
    void flippingTheFlagOnPlansExactlyOneDropAndOneCreate(Connection connection)
            throws SQLException {
        reconcile(connection, tableWith(new IndexMeta(List.of("email"), true, "")));
        String oldName = catalogIndexes(connection).getFirst().name();
        TableMeta flipped = tableWith(flagged("email", ""));

        List<SchemaOperation> plan = reconcile(connection, flipped);

        assertThat(plan).hasSize(2);
        assertThat(plan)
                .filteredOn(operation -> operation instanceof SchemaOperation.DropIndex)
                .extracting(operation -> ((SchemaOperation.DropIndex) operation).indexName())
                .containsExactly(oldName);
        assertThat(plan)
                .filteredOn(operation -> operation instanceof SchemaOperation.CreateIndex)
                .extracting(operation -> ((SchemaOperation.CreateIndex) operation).index())
                .containsExactly(flagged("email", ""));
        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst().nullsNotDistinct()).isTrue();
        assertThat(reconcile(connection, flipped)).as("converged after the flip").isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-ANNOTATION-14, DATABASE-POSTGRES-INTROSPECT-12.
    @Test
    void flippingTheFlagOffPlansExactlyOneDropAndOneCreate(Connection connection)
            throws SQLException {
        reconcile(connection, tableWith(flagged("email", "")));
        String oldName = catalogIndexes(connection).getFirst().name();
        TableMeta flipped = tableWith(new IndexMeta(List.of("email"), true, ""));

        List<SchemaOperation> plan = reconcile(connection, flipped);

        assertThat(plan).hasSize(2);
        assertThat(plan)
                .filteredOn(operation -> operation instanceof SchemaOperation.DropIndex)
                .extracting(operation -> ((SchemaOperation.DropIndex) operation).indexName())
                .containsExactly(oldName);
        assertThat(plan)
                .filteredOn(operation -> operation instanceof SchemaOperation.CreateIndex)
                .hasSize(1);
        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst().nullsNotDistinct()).isFalse();
        assertThat(reconcile(connection, flipped)).as("converged after the flip").isEmpty();
    }

    // Pins DATABASE-POSTGRES-NAMING-14, DATABASE-CORE-RECONCILE-6.
    @Test
    void theFlaggedAndThePlainUniqueIndexOverTheSameColumnCoexistWithoutANameCollision(
            Connection connection) throws SQLException {
        TableMeta desired =
                new TableMeta(
                        TABLE,
                        SchemaMode.MANAGED,
                        List.of(EMAIL, TENANT),
                        List.of(new IndexMeta(List.of("email"), true, ""), flagged("email", "")));

        reconcile(connection, desired);

        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(2);
        assertThat(indexes).extracting(CatalogIndex::name).doesNotHaveDuplicates();
        assertThat(indexes)
                .extracting(CatalogIndex::nullsNotDistinct)
                .containsExactlyInAnyOrder(true, false);
        assertThat(indexes)
                .filteredOn(index -> !index.nullsNotDistinct())
                .extracting(CatalogIndex::name)
                .containsExactly(TABLE + "_ix_email_u");
        assertThat(reconcile(connection, desired)).isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-POSTGRES-INTROSPECT-12,
    // DATABASE-POSTGRES-UNMATCHABLE-6.
    @Test
    void anExistingHandMadeNullsNotDistinctIndexMatchesTheModelByDefinition(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "email varchar(100), tenant varchar(50))");
            statement.execute(
                    "CREATE UNIQUE INDEX hand_made_nnd ON "
                            + TABLE
                            + " (email) NULLS NOT DISTINCT");
        }

        assertThat(reconcile(connection, tableWith(flagged("email", ""))))
                .as(
                        "a hand-made NULLS NOT DISTINCT unique index under any name equals the flagged definition")
                .isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-ANNOTATION-14, DATABASE-POSTGRES-NAMING-14.
    @Test
    void anExistingPlainUniqueIndexStillPlansNothing(Connection connection) throws SQLException {
        TableMeta desired = tableWith(new IndexMeta(List.of("email"), true, ""));
        reconcile(connection, desired);

        List<CatalogIndex> indexes = catalogIndexes(connection);
        assertThat(indexes).hasSize(1);
        assertThat(indexes.getFirst().name()).isEqualTo(TABLE + "_ix_email_u");
        assertThat(indexes.getFirst().nullsNotDistinct()).isFalse();
        assertThat(reconcile(connection, desired)).isEmpty();
    }

    // Pins DATABASE-CORE-RECONCILE-6, DATABASE-POSTGRES-INTROSPECT-12.
    @Test
    void anExistingHandMadePlainUniqueIndexStillMatchesAPlainModelIndex(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE "
                            + TABLE
                            + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "email varchar(100), tenant varchar(50))");
            statement.execute("CREATE UNIQUE INDEX hand_made_unique ON " + TABLE + " (email)");
        }

        assertThat(reconcile(connection, tableWith(new IndexMeta(List.of("email"), true, ""))))
                .as(
                        "a plain hand-made unique index reports no flag and equals the plain model definition")
                .isEmpty();
    }

    // --------------------------------------------------------------------------------------------

    private static @NotNull IndexMeta flagged(@NotNull String column, @NotNull String where) {
        return new IndexMeta(
                List.of(column), true, where, IndexMethod.BTREE, GinOperatorClass.JSONB_OPS, true);
    }

    private static @NotNull TableMeta tableWith(@NotNull IndexMeta index) {
        return new TableMeta(TABLE, SchemaMode.MANAGED, List.of(EMAIL, TENANT), List.of(index));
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
            boolean unique,
            boolean nullsNotDistinct,
            @NotNull String definition) {}

    /** Every non-primary index of {@link #TABLE}, read from {@code pg_index} and {@code pg_indexes}. */
    private static @NotNull List<CatalogIndex> catalogIndexes(@NotNull Connection connection)
            throws SQLException {
        String sql =
                "SELECT c.relname, ix.indisunique, ix.indnullsnotdistinct, pgi.indexdef "
                        + "FROM pg_catalog.pg_index ix "
                        + "JOIN pg_catalog.pg_class c ON c.oid = ix.indexrelid "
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
                                    rs.getBoolean("indisunique"),
                                    rs.getBoolean("indnullsnotdistinct"),
                                    rs.getString("indexdef")));
                }
            }
        }
        return indexes;
    }
}
