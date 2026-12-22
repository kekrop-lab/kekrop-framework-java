package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.kekrop.database.it.SchemaIntrospectionColumnsIT.onlyTable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.schema.ActualTable;
import org.kekrop.database.core.schema.IdColumnState;
import org.kekrop.database.core.schema.NamedForeignKey;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-database pins of {@link PostgresDialect#introspect} facts the other {@code SchemaIntrospection*IT}
 * suites do not pin whole: which relations are listed and from where they are read, the types outside the
 * reverse mapping, the enum-class carrier, a foreign key's prefix-stripped referenced table, the index
 * predicate rules around a comment, and the exact shape of the trailing markers of an unmatchable index.
 */
@ExtendWith(PostgresItExtension.class)
class SchemaIntrospectionScopeIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    // Pins DATABASE-POSTGRES-INTROSPECT-1.
    @Test
    void onlyOrdinaryTablesOfTheCurrentSchemaAreListed(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE scope_real (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "name varchar(10))");
            statement.execute("CREATE VIEW scope_view AS SELECT id FROM scope_real");
            statement.execute(
                    "CREATE MATERIALIZED VIEW scope_matview AS SELECT id FROM scope_real");
            statement.execute(
                    "CREATE TABLE scope_partitioned (id bigint, region int) PARTITION BY RANGE (region)");
            statement.execute("CREATE SEQUENCE scope_seq");
            statement.execute("DROP SCHEMA IF EXISTS scope_other CASCADE");
            statement.execute("CREATE SCHEMA scope_other");
        }
        try {
            try (Statement statement = connection.createStatement()) {
                statement.execute(
                        "CREATE TABLE scope_other.scope_foreign (id bigint GENERATED ALWAYS AS IDENTITY "
                                + "PRIMARY KEY)");
            }

            List<ActualTable> inPublic = DIALECT.introspect(connection, "");
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET search_path TO scope_other");
            }
            List<ActualTable> inOther = DIALECT.introspect(connection, "");

            assertThat(inPublic)
                    .extracting(ActualTable::physicalName)
                    .containsExactly("scope_real");
            assertThat(inOther)
                    .extracting(ActualTable::physicalName)
                    .containsExactly("scope_foreign");
        } finally {
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET search_path TO public");
                statement.execute("DROP SCHEMA IF EXISTS scope_other CASCADE");
            }
        }
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-1.
    @Test
    void introspectionReadsPgCatalogOnlyAndNeverInformationSchemaOrJdbcMetadata(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE catalog_parent (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "code varchar(20) NOT NULL, UNIQUE (code))");
            statement.execute(
                    "CREATE TABLE catalog_child (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "name varchar(30), parent_id bigint REFERENCES catalog_parent (id))");
            statement.execute(
                    "CREATE INDEX catalog_child_ix_name ON catalog_child (name) WHERE name IS NOT NULL");
        }
        List<String> sql = new ArrayList<>();
        List<String> connectionCalls = new ArrayList<>();
        Connection recording = recordingConnection(connection, sql, connectionCalls);

        List<ActualTable> tables = DIALECT.introspect(recording, "");

        assertThat(tables)
                .extracting(ActualTable::physicalName)
                .containsExactlyInAnyOrder("catalog_parent", "catalog_child");
        assertThat(sql).isNotEmpty();
        assertThat(sql)
                .allSatisfy(statementText ->
                        assertThat(statementText.toLowerCase(Locale.ROOT))
                                .contains("pg_catalog.")
                                .doesNotContain("information_schema"));
        assertThat(connectionCalls).doesNotContain("getMetaData");
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-3, DATABASE-POSTGRES-INTROSPECT-11.
    @Test
    void foreignKeyReferencedTableAndOwnTableAreStrippedOfThePrefixWhilePhysicalNameIsKept(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE kekrop_parent (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY)");
            statement.execute(
                    "CREATE TABLE kekrop_child (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "parent_id bigint NOT NULL REFERENCES kekrop_parent (id), zoned timestamp)");
        }

        ActualTable child = onlyTable(DIALECT.introspect(connection, "kekrop_"), "kekrop_child");

        assertThat(child.physicalName()).isEqualTo("kekrop_child");
        assertThat(child.meta().name()).isEqualTo("child");
        assertThat(child.meta().schemaMode()).isEqualTo(SchemaMode.MANAGED);
        assertThat(child.idState()).isEqualTo(IdColumnState.OK);
        assertThat(child.meta().attributes())
                .extracting(AttributeMeta::name)
                .containsExactly("parent_id");
        assertThat(child.unmappableColumns()).containsExactly("zoned");
        assertThat(child.foreignKeys()).hasSize(1);
        NamedForeignKey foreignKey = child.foreignKeys().getFirst();
        assertThat(foreignKey.column()).isEqualTo("parent_id");
        assertThat(foreignKey.referencedTable()).isEqualTo("parent");
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-7.
    @Test
    void anyOtherPhysicalTypeNameIsReportedAsUnmappableAndNeverGuessed(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE other_types ("
                            + "id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "json_col json, "
                            + "ip_col inet, "
                            + "money_col money, "
                            + "float_col real, "
                            + "small_col smallint, "
                            + "fixed_col char(5), "
                            + "zoneless_ts timestamp, "
                            + "unbounded_varchar varchar, "
                            + "bare_numeric numeric, "
                            + "mapped_ok integer)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "other_types");

        assertThat(table.unmappableColumns())
                .containsExactlyInAnyOrder(
                        "json_col",
                        "ip_col",
                        "money_col",
                        "float_col",
                        "small_col",
                        "fixed_col",
                        "zoneless_ts",
                        "unbounded_varchar",
                        "bare_numeric");
        assertThat(table.meta().attributes())
                .extracting(AttributeMeta::name)
                .containsExactly("mapped_ok");
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-10.
    @Test
    void varcharColumnReadsBackAsStringWithNoEnumClass(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            // The rendering of an ENUM column, byte for byte (the dialect renders ENUM as
            // varchar(length)).
            statement.execute(
                    "CREATE TABLE enum_like (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "status varchar(20) NOT NULL)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "enum_like");

        AttributeMeta status = table.meta().attributes().getFirst();
        assertThat(status.name()).isEqualTo("status");
        assertThat(status.type()).isEqualTo(ColumnType.STRING);
        assertThat(status.length()).isEqualTo(20);
        assertThat(status.enumClass()).isNull();
    }

    // Pins DATABASE-POSTGRES-INTROSPECT-13.
    @Test
    void commentOnAnIndexWithoutAPredicateIsIgnoredEntirely(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE commented_plain (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "name varchar(50))");
            statement.execute("CREATE INDEX commented_plain_ix_name ON commented_plain (name)");
            statement.execute("COMMENT ON INDEX commented_plain_ix_name IS 'name IS NOT NULL'");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "commented_plain");

        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition())
                .isEqualTo(new IndexMeta(List.of("name"), false, ""));
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-2.
    @Test
    void expressionKeyIndexReportsTheExpressionTextInTheKeyColumnSlot(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE expr_text_table (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "name varchar(50))");
            statement.execute(
                    "CREATE INDEX expr_text_table_ix_lower ON expr_text_table (lower(name))");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "expr_text_table");

        assertThat(table.indexes()).hasSize(1);
        List<String> columns = table.indexes().getFirst().definition().columns();
        assertThat(columns.getFirst()).isEqualTo("lower(name::text)");
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-3.
    @Test
    void multiColumnForeignKeyJoinsItsColumnsWithACommaInConstraintKeyOrder(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE fk_order_target (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "k1 integer NOT NULL, k2 integer NOT NULL, UNIQUE (k1, k2))");
            // The table declares col_one before col_two; the constraint's key lists col_two first.
            statement.execute(
                    "CREATE TABLE fk_order_child (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "col_one integer NOT NULL, col_two integer NOT NULL, "
                            + "FOREIGN KEY (col_two, col_one) REFERENCES fk_order_target (k1, k2))");
        }

        ActualTable child = onlyTable(DIALECT.introspect(connection, ""), "fk_order_child");

        assertThat(child.foreignKeys()).hasSize(1);
        assertThat(child.foreignKeys().getFirst().column()).isEqualTo("col_two,col_one");
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-4.
    @Test
    void includeColumnsFoldIntoOneTrailingMarkerJoinedWithCommaAndSpace(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE include_exact_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, a varchar(20), b varchar(20), c varchar(20))");
            statement.execute(
                    "CREATE INDEX include_exact_table_ix_a ON include_exact_table (a) INCLUDE (b, c)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "include_exact_table");

        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition().columns())
                .containsExactly("a", "INCLUDE(b, c)");
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-5, DATABASE-POSTGRES-UNMATCHABLE-4.
    @Test
    void nonBtreeAccessMethodMarkerComesAfterTheIncludeMarker(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE gist_include_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, span int4range, note varchar(20))");
            statement.execute(
                    "CREATE INDEX gist_include_table_ix_span ON gist_include_table USING gist (span) "
                            + "INCLUDE (note)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "gist_include_table");

        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition().columns())
                .containsExactly("span", "INCLUDE(note)", "USING(gist)");
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-6.
    @Test
    void nullsNotDistinctIsTheFlagAndAddsNoMarkerAfterTheOtherTrailingMarkers(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE nnd_order_table (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                            + "email varchar(50), note varchar(20))");
            statement.execute(
                    "CREATE UNIQUE INDEX nnd_order_table_ix_email ON nnd_order_table "
                            + "(email DESC) INCLUDE (note) NULLS NOT DISTINCT");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "nnd_order_table");

        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition().columns())
                .containsExactly("email", "INCLUDE(note)", "MODIFIERS(0:DESC NULLS FIRST)");
        assertThat(table.indexes().getFirst().definition().nullsNotDistinct()).isTrue();
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-7.
    @Test
    void modifiersAreSpaceJoinedInCollateOpclassDescNullsFirstOrderAndUnmodifiedColumnsAddNothing(
            Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE modifier_order_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, plain_col varchar(50), email varchar(50))");
            statement.execute(
                    "CREATE INDEX modifier_order_table_ix ON modifier_order_table "
                            + "(plain_col, email COLLATE \"C\" varchar_pattern_ops DESC)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "modifier_order_table");

        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition().columns())
                .containsExactly(
                        "plain_col",
                        "email",
                        "MODIFIERS(1:COLLATE(C) OPCLASS(varchar_pattern_ops) DESC NULLS FIRST)");
    }

    // Pins DATABASE-POSTGRES-UNMATCHABLE-10.
    @Test
    void indexOnANonCollatableColumnReportsNoCollationMarker(Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE non_collatable_table (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, age integer)");
            statement.execute(
                    "CREATE INDEX non_collatable_table_ix_age ON non_collatable_table (age)");
        }

        ActualTable table = onlyTable(DIALECT.introspect(connection, ""), "non_collatable_table");

        assertThat(table.indexes()).hasSize(1);
        assertThat(table.indexes().getFirst().definition())
                .isEqualTo(new IndexMeta(List.of("age"), false, ""));
    }

    // ------------------------------------------------------------------------------------------------

    /**
     * A {@link Connection} that delegates to {@code real} and records every statement text prepared or
     * executed through it, plus the name of every method called on the connection itself.
     */
    private static @NotNull Connection recordingConnection(
            @NotNull Connection real,
            @NotNull List<String> sql,
            @NotNull List<String> connectionCalls) {
        return (Connection)
                Proxy.newProxyInstance(
                        SchemaIntrospectionScopeIT.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) -> {
                            connectionCalls.add(method.getName());
                            Object result = invoke(real, method, args);
                            if (method.getName().equals("prepareStatement")
                                    && args != null
                                    && args[0] instanceof String text) {
                                sql.add(text);
                            }
                            if (method.getName().equals("createStatement")) {
                                return recordingStatement((Statement) result, sql);
                            }
                            return result;
                        });
    }

    private static @NotNull Statement recordingStatement(
            @NotNull Statement real, @NotNull List<String> sql) {
        return (Statement)
                Proxy.newProxyInstance(
                        SchemaIntrospectionScopeIT.class.getClassLoader(),
                        new Class<?>[] {Statement.class},
                        (proxy, method, args) -> {
                            if ((method.getName().equals("executeQuery")
                                            || method.getName().equals("execute"))
                                    && args != null
                                    && args[0] instanceof String text) {
                                sql.add(text);
                            }
                            return invoke(real, method, args);
                        });
    }

    private static Object invoke(Object target, java.lang.reflect.Method method, Object[] args)
            throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }
}
