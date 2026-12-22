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
import org.kekrop.database.core.schema.NamedIndex;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-database coverage of how {@link PostgresDialect#introspect} reads a {@code gin} index over text
 * columns that use {@code gin_trgm_ops}: it reports {@code GIN} with the {@code TRGM_OPS} operator class and
 * no unmatchable marker, while a {@code gin} index mixing {@code jsonb} and text key columns is still read
 * with its marker and never equals a model index.
 */
@ExtendWith(PostgresItExtension.class)
class SchemaIntrospectionTrgmIndexIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    // Pins DATABASE-POSTGRES-INTROSPECT-19, DATABASE-POSTGRES-UNMATCHABLE-5,
    // DATABASE-POSTGRES-UNMATCHABLE-9.
    @Test
    void ginIndexOverAVarcharAndOverATextColumnReportsGinWithTrgmOpsAndNoMarker(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm");
            statement.execute(
                    "CREATE TABLE trgm_single_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, name varchar(50), body text)");
            statement.execute(
                    "CREATE INDEX trgm_single_table_ix_name ON trgm_single_table "
                            + "USING gin (name gin_trgm_ops)");
            statement.execute(
                    "CREATE INDEX trgm_single_table_ix_body ON trgm_single_table "
                            + "USING gin (body gin_trgm_ops)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "trgm_single_table");

        assertThat(table.indexes()).hasSize(2);
        assertThat(table.indexes())
                .extracting(NamedIndex::definition)
                .containsExactlyInAnyOrder(
                        new IndexMeta(
                                List.of("name"),
                                false,
                                "",
                                IndexMethod.GIN,
                                GinOperatorClass.TRGM_OPS),
                        new IndexMeta(
                                List.of("body"),
                                false,
                                "",
                                IndexMethod.GIN,
                                GinOperatorClass.TRGM_OPS));
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-19.
    @Test
    void aMultiColumnTrgmIndexKeepsItsColumnOrderAndReportsTrgmOps(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm");
            statement.execute(
                    "CREATE TABLE trgm_multi_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, name varchar(50), body text)");
            statement.execute(
                    "CREATE INDEX trgm_multi_table_ix ON trgm_multi_table "
                            + "USING gin (name gin_trgm_ops, body gin_trgm_ops)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "trgm_multi_table");

        assertThat(table.indexes())
                .singleElement()
                .satisfies(index ->
                        assertThat(index.definition())
                                .isEqualTo(
                                        new IndexMeta(
                                                List.of("name", "body"),
                                                false,
                                                "",
                                                IndexMethod.GIN,
                                                GinOperatorClass.TRGM_OPS)));
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-19, DATABASE-POSTGRES-INTROSPECT-18.
    @Test
    void aPartialTrgmIndexKeepsItsPredicate(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm");
            statement.execute(
                    "CREATE TABLE trgm_partial_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, body text)");
            statement.execute(
                    "CREATE INDEX trgm_partial_table_ix_body ON trgm_partial_table "
                            + "USING gin (body gin_trgm_ops) WHERE body IS NOT NULL");
            statement.execute("COMMENT ON INDEX trgm_partial_table_ix_body IS 'body IS NOT NULL'");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "trgm_partial_table");

        assertThat(table.indexes())
                .singleElement()
                .satisfies(index ->
                        assertThat(index.definition())
                                .isEqualTo(
                                        new IndexMeta(
                                                List.of("body"),
                                                false,
                                                "body IS NOT NULL",
                                                IndexMethod.GIN,
                                                GinOperatorClass.TRGM_OPS)));
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-19, DATABASE-POSTGRES-UNMATCHABLE-5,
    // DATABASE-POSTGRES-UNMATCHABLE-9.
    @Test
    void ginIndexMixingJsonbAndTextColumnsStillCarriesTheUsingMarker(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm");
            statement.execute(
                    "CREATE TABLE trgm_mixed_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, doc jsonb, name text)");
            statement.execute(
                    "CREATE INDEX trgm_mixed_table_ix ON trgm_mixed_table "
                            + "USING gin (doc jsonb_ops, name gin_trgm_ops)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "trgm_mixed_table");

        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition().columns()).contains("USING(gin)");
        assertThat(table.indexes().getFirst().definition())
                .isNotEqualTo(
                        new IndexMeta(
                                List.of("doc", "name"),
                                false,
                                "",
                                IndexMethod.GIN,
                                GinOperatorClass.TRGM_OPS));
        assertThat(table.indexes().getFirst().definition())
                .isNotEqualTo(
                        new IndexMeta(
                                List.of("doc", "name"),
                                false,
                                "",
                                IndexMethod.GIN,
                                GinOperatorClass.JSONB_OPS));
    }
}
