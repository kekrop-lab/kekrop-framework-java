package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.database.it.SchemaIntrospectionColumnsIT.onlyTable;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.GinOperatorClass;
import org.kekrop.database.IndexMethod;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-database coverage of how {@link PostgresDialect#introspect} reads an index's access method and GIN
 * operator class back: a {@code gin} index over {@code jsonb} columns reports its method and operator class
 * and carries no unmatchable marker, while a {@code gist} or {@code hash} index, a {@code gin} index over a
 * non-{@code jsonb} column and a non-default operator class on a B-tree index are still read with their
 * markers and never equal a model index.
 */
@ExtendWith(PostgresItExtension.class)
class SchemaIntrospectionGinIndexIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    // Pins DATABASE-POSTGRES-INTROSPECT-18, DATABASE-POSTGRES-UNMATCHABLE-5.
    @Test
    void ginIndexOverAJsonbColumnReportsGinWithTheDefaultOperatorClassAndNoMarker(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE gin_default_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, doc jsonb)");
            statement.execute(
                    "CREATE INDEX gin_default_table_ix_doc ON gin_default_table USING gin (doc)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "gin_default_table");

        assertThat(table.indexes()).hasSize(1);
        IndexMeta definition = table.indexes().getFirst().definition();
        assertThat(definition.columns()).hasSize(1);
        assertThat(definition.columns().getFirst()).isEqualToIgnoringCase("doc");
        assertThat(definition)
                .isEqualTo(
                        new IndexMeta(
                                List.of(definition.columns().getFirst()),
                                false,
                                "",
                                IndexMethod.GIN,
                                GinOperatorClass.JSONB_OPS));
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-18, DATABASE-POSTGRES-UNMATCHABLE-5,
    // DATABASE-POSTGRES-UNMATCHABLE-9.
    @Test
    void ginIndexWithJsonbPathOpsReportsThatOperatorClassAndNoMarker(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE gin_path_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, doc jsonb)");
            statement.execute(
                    "CREATE INDEX gin_path_table_ix_doc ON gin_path_table "
                            + "USING gin (doc jsonb_path_ops)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "gin_path_table");

        assertThat(table.indexes()).hasSize(1);
        IndexMeta definition = table.indexes().getFirst().definition();
        assertThat(definition.columns()).hasSize(1);
        assertThat(definition.method()).isEqualTo(IndexMethod.GIN);
        assertThat(definition.operatorClass()).isEqualTo(GinOperatorClass.JSONB_PATH_OPS);
        assertThat(definition.columns().getFirst()).isEqualToIgnoringCase("doc");
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-18.
    @Test
    void anExplicitJsonbOpsEqualsTheDefaultAndAPartialGinIndexKeepsItsPredicate(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE gin_explicit_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, doc jsonb)");
            statement.execute(
                    "CREATE INDEX gin_explicit_table_ix_doc ON gin_explicit_table "
                            + "USING gin (doc jsonb_ops) WHERE doc IS NOT NULL");
            statement.execute("COMMENT ON INDEX gin_explicit_table_ix_doc IS 'doc IS NOT NULL'");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "gin_explicit_table");

        assertThat(table.indexes()).hasSize(1);
        IndexMeta definition = table.indexes().getFirst().definition();
        assertThat(definition.columns()).hasSize(1);
        assertThat(definition)
                .isEqualTo(
                        new IndexMeta(
                                List.of(definition.columns().getFirst()),
                                false,
                                "doc IS NOT NULL",
                                IndexMethod.GIN,
                                GinOperatorClass.JSONB_OPS));
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-18.
    @Test
    void aBtreeIndexReportsBtreeWithTheDefaultOperatorClass(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE btree_default_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email varchar(50))");
            statement.execute(
                    "CREATE INDEX btree_default_table_ix_email ON btree_default_table (email)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "btree_default_table");

        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition())
                .isEqualTo(new IndexMeta(List.of("email"), false, ""));
        assertThat(table.indexes().getFirst().definition().method()).isEqualTo(IndexMethod.BTREE);
        assertThat(table.indexes().getFirst().definition().operatorClass())
                .isEqualTo(GinOperatorClass.JSONB_OPS);
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-5, DATABASE-POSTGRES-INTROSPECT-18.
    @Test
    void ginIndexOverANonJsonbColumnStillCarriesTheUsingMarker(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE gin_array_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, tags integer[])");
            statement.execute(
                    "CREATE INDEX gin_array_table_ix_tags ON gin_array_table USING gin (tags)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "gin_array_table");

        assertThat(table.indexes()).hasSize(1);
        List<String> columns = table.indexes().getFirst().definition().columns();
        assertThat(columns).containsExactlyInAnyOrder("tags", "USING(gin)");
        assertThat(table.indexes().getFirst().definition())
                .isNotEqualTo(
                        new IndexMeta(
                                List.of("tags"),
                                false,
                                "",
                                IndexMethod.GIN,
                                GinOperatorClass.JSONB_OPS));
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-5, DATABASE-POSTGRES-INTROSPECT-18.
    @Test
    void gistAndHashIndexesStillCarryTheUsingMarker(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE gist_hash_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, span int4range, email varchar(50))");
            statement.execute(
                    "CREATE INDEX gist_hash_table_ix_span ON gist_hash_table USING gist (span)");
            statement.execute(
                    "CREATE INDEX gist_hash_table_ix_email ON gist_hash_table USING hash (email)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "gist_hash_table");

        assertThat(table.indexes()).hasSize(2);
        assertThat(table.indexes())
                .extracting(index -> index.definition().columns())
                .anySatisfy(columns -> assertThat(columns).contains("USING(gist)"))
                .anySatisfy(columns -> assertThat(columns).contains("USING(hash)"));
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-9, DATABASE-POSTGRES-INTROSPECT-18.
    @Test
    void aNonDefaultOperatorClassOnABtreeIndexIsStillMarked(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE btree_opclass_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, email varchar(50))");
            statement.execute(
                    "CREATE INDEX btree_opclass_table_ix_email ON btree_opclass_table "
                            + "(email varchar_pattern_ops)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "btree_opclass_table");

        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition().columns())
                .contains("MODIFIERS(0:OPCLASS(varchar_pattern_ops))");
    }
}
