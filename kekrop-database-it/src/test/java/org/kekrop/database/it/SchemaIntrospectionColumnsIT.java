package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.IdColumnState;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-database coverage of {@link PostgresDialect#introspect} table/column/type/nullability read-back
 * (facts DATABASE-POSTGRES-INTROSPECT-1 to DATABASE-POSTGRES-INTROSPECT-8): the reverse of the
 * type table (this task), the table-name-prefix contract including its
 * case-insensitive matching, unmappable-column reporting (also), and
 * two shape corners: a table with zero user columns beyond the surrogate id, and several prefixed tables
 * introspected together in one call.
 */
@ExtendWith(PostgresItExtension.class)
class SchemaIntrospectionColumnsIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    // Pins DATABASE-POSTGRES-INTROSPECT-6, DATABASE-CORE-RECONCILE-23.
    @Test
    void jsonbColumnIntrospectsAsJsonbAndIsNeverReportedUnmappable(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE jsonb_types ("
                            + "id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "doc jsonb NOT NULL, "
                            + "opt_doc jsonb"
                            + ")");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "jsonb_types");

        assertThat(table.unmappableColumns()).isEmpty();
        assertThat(attribute(table, "doc"))
                .isEqualTo(new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, true, null));
        assertThat(attribute(table, "opt_doc"))
                .isEqualTo(new AttributeMeta("opt_doc", ColumnType.JSONB, -1, -1, -1, false, null));
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-6.
    @Test
    void mappedColumnTypesRoundTripToTheirLogicalColumnTypeWithLengthPrecisionScaleAndNullability(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE mapped_types ("
                            + "id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "str_col varchar(120) NOT NULL, "
                            + "text_col text, "
                            + "int_col integer, "
                            + "long_col bigint NOT NULL, "
                            + "bool_col boolean, "
                            + "dec_col numeric(12, 3) NOT NULL, "
                            + "date_col date, "
                            + "ts_col timestamptz NOT NULL"
                            + ")");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "mapped_types");

        assertThat(table.physicalName()).isEqualTo("mapped_types");
        assertThat(table.meta().name()).isEqualTo("mapped_types");
        assertThat(table.unmappableColumns()).isEmpty();
        // The framework-owned surrogate id is never a TableMeta.attributes entry.
        assertThat(table.meta().attributes()).extracting(AttributeMeta::name).doesNotContain("id");

        assertThat(attribute(table, "str_col"))
                .isEqualTo(
                        new AttributeMeta("str_col", ColumnType.STRING, 120, -1, -1, true, null));
        assertThat(attribute(table, "text_col"))
                .isEqualTo(new AttributeMeta("text_col", ColumnType.TEXT, -1, -1, -1, false, null));
        assertThat(attribute(table, "int_col"))
                .isEqualTo(new AttributeMeta("int_col", ColumnType.INT, -1, -1, -1, false, null));
        assertThat(attribute(table, "long_col"))
                .isEqualTo(new AttributeMeta("long_col", ColumnType.LONG, -1, -1, -1, true, null));
        assertThat(attribute(table, "bool_col"))
                .isEqualTo(new AttributeMeta("bool_col", ColumnType.BOOL, -1, -1, -1, false, null));
        assertThat(attribute(table, "dec_col"))
                .isEqualTo(new AttributeMeta("dec_col", ColumnType.DECIMAL, -1, 12, 3, true, null));
        assertThat(attribute(table, "date_col"))
                .isEqualTo(new AttributeMeta("date_col", ColumnType.DATE, -1, -1, -1, false, null));
        assertThat(attribute(table, "ts_col"))
                .isEqualTo(
                        new AttributeMeta("ts_col", ColumnType.TIMESTAMP, -1, -1, -1, true, null));
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-2, DATABASE-POSTGRES-INTROSPECT-3.
    @Test
    void tablePrefixIsStrippedFromTheLogicalNameButKeptInThePhysicalName(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE kekrop_widgets (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY)");
            statement.execute(
                    "CREATE TABLE other_app_table (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY)");
        }

        List<ActualTable> tables = DIALECT.introspect(connection, "kekrop_");

        // Only the prefixed table is reported at all — "only tables whose physical name starts with
        // [tablePrefix] are reported" (the Dialect#introspect contract).
        assertThat(tables).hasSize(1);
        ActualTable table = tables.getFirst();
        assertThat(table.physicalName()).isEqualTo("kekrop_widgets");
        assertThat(table.meta().name()).isEqualTo("widgets");
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-7.
    @Test
    void unmappablePhysicalTypesAreReportedSeparatelyNeverAsAnAttribute(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            // The strict inverse of the table (this task's): a zone-less
            // timestamp, an unbounded varchar, and a bare (unparameterized) numeric each have no
            // logical
            // mapping and must never be guessed into a ColumnType.
            statement.execute(
                    "CREATE TABLE unmappable_types ("
                            + "id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "zoneless_ts timestamp, "
                            + "unbounded_varchar varchar, "
                            + "bare_numeric numeric, "
                            + "mapped_ok integer"
                            + ")");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "unmappable_types");

        assertThat(table.unmappableColumns())
                .containsExactlyInAnyOrder("zoneless_ts", "unbounded_varchar", "bare_numeric");
        assertThat(table.meta().attributes())
                .extracting(AttributeMeta::name)
                .containsExactly("mapped_ok");
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-8.
    @Test
    void idOnlyEntityWithNoUserColumnsIntrospectsWithEmptyAttributesAndNoUnmappableColumns(
            Connection connection) throws SQLException {
        // The id-only entity shape: a framework-owned surrogate id with zero
        // user @Attribute fields, a shape the contract never forbids. introspect() must not choke
        // on a
        // table whose only column is the id — meta().attributes() and unmappableColumns() are both
        // simply empty, never null or a synthetic placeholder.
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE id_only (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "id_only");

        assertThat(table.meta().attributes()).isEmpty();
        assertThat(table.unmappableColumns()).isEmpty();
        assertThat(table.idState()).isEqualTo(IdColumnState.OK);
    }

    @Test
    void multiplePrefixedTablesIntrospectedTogetherEachReportOnlyTheirOwnColumns(
            Connection connection) throws SQLException {
        // A single introspect call walks every prefix-matching table in one pass — this
        // guards against columns from one table leaking into another's ActualTable across that
        // loop.
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE kekrop_first (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "first_only integer)");
            statement.execute(
                    "CREATE TABLE kekrop_second (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "second_only varchar(10))");
        }

        List<ActualTable> tables = DIALECT.introspect(connection, "kekrop_");

        assertThat(tables).hasSize(2);
        ActualTable first = onlyTable(tables, "kekrop_first");
        ActualTable second = onlyTable(tables, "kekrop_second");
        assertThat(first.meta().name()).isEqualTo("first");
        assertThat(first.meta().attributes())
                .extracting(AttributeMeta::name)
                .containsExactly("first_only");
        assertThat(second.meta().name()).isEqualTo("second");
        assertThat(second.meta().attributes())
                .extracting(AttributeMeta::name)
                .containsExactly("second_only");
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-2.
    @Test
    void tablePrefixMatchingIsCaseInsensitiveEvenWhenTheConfiguredPrefixItselfIsUppercase(
            Connection connection) throws SQLException {
        // Rework round 1,; mechanic updated introspect's own prefix filter compares via
        // physicalName.regionMatches(true, 0, tablePrefix, 0, tablePrefix.length()) — a
        // case-insensitive,
        // per-character comparison, never folding either side. PostgreSQL always folds an unquoted
        // physical table name to lower case, but tablePrefix is
        // KekropDatabaseConfig.tableNamePrefix()
        // exactly as configured — a caller may legally configure "KEKROP_" (upper case). Without
        // the
        // case-insensitive comparison, this table would never be found, every open() after the
        // first
        // would then attempt to re-create it and fail with "relation already exists" (the exact
        // non-convergence exists to rule out).
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE kekrop_upper_case_prefix "
                            + "(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY)");
        }

        List<ActualTable> tables = DIALECT.introspect(connection, "KEKROP_");

        assertThat(tables).hasSize(1);
        ActualTable table = tables.getFirst();
        assertThat(table.physicalName()).isEqualTo("kekrop_upper_case_prefix");
        assertThat(table.meta().name()).isEqualTo("upper_case_prefix");
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-5.
    @Test
    void numericNegativeScaleAndMinimalVarcharLengthDecodeCorrectly(Connection connection)
            throws SQLException {
        // Rework round 1, a numeric's scale is decoded from a SIGNED low-11-bit field of its
        // typmod (PostgreSQL >= 15 supports a negative scale, e.g. numeric(5,-2)) — a naive
        // unsigned mask
        // previously reported large positive garbage (2046) instead. varchar(1) is the
        // minimal-length
        // boundary for the atttypmod - 4 decode.
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE numeric_edge_values ("
                            + "id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "narrow varchar(1), "
                            + "neg_scale numeric(5, -2)"
                            + ")");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "numeric_edge_values");

        assertThat(attribute(table, "narrow"))
                .isEqualTo(new AttributeMeta("narrow", ColumnType.STRING, 1, -1, -1, false, null));
        assertThat(attribute(table, "neg_scale"))
                .isEqualTo(
                        new AttributeMeta("neg_scale", ColumnType.DECIMAL, -1, 5, -2, false, null));
    }

    private static @NotNull AttributeMeta attribute(
            @NotNull ActualTable table, @NotNull String name) {
        return table.meta().attributes().stream()
                .filter(a -> a.name().equals(name))
                .findFirst()
                .orElseThrow(
                        () -> new AssertionError("no attribute named '" + name + "' in " + table));
    }

    static @NotNull ActualTable onlyTable(
            @NotNull List<@NotNull ActualTable> tables, @NotNull String physicalName) {
        return tables.stream()
                .filter(t -> t.physicalName().equals(physicalName))
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError(
                                "no table named '" + physicalName + "' among " + tables));
    }
}
