package org.kekrop.database.postgres;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;

// Pins DATABASE-POSTGRES-COLLATION-1, DATABASE-POSTGRES-DDL-5, DATABASE-POSTGRES-DDL-8,
// DATABASE-POSTGRES-COLLATION-3.
/**
 * SQL-text pins of a declared column collation in {@link PostgresDialect}: the {@code COLLATE} clause in
 * {@code CREATE TABLE}, {@code ADD COLUMN} and {@code ALTER COLUMN ... TYPE}, the name always quoted as an
 * identifier with a double quote inside it doubled, no clause for a column without a collation, and the
 * encoding restriction of the existence query. No live database; the behaviour against real PostgreSQL is
 * pinned by the {@code ColumnCollation*IT} suites.
 */
@DisplayName("PostgresDialect column collation")
class PostgresDialectCollationTest {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    private static @NotNull AttributeMeta column(
            @NotNull ColumnType type, boolean notNull, @Nullable String collation) {
        return new AttributeMeta(
                "name",
                type,
                type == ColumnType.STRING ? 50 : -1,
                -1,
                -1,
                notNull,
                null,
                null,
                collation);
    }

    @Test
    @DisplayName("CREATE TABLE renders COLLATE on a STRING and a TEXT column, before NOT NULL")
    void createTableRendersCollate() {
        TableMeta table =
                new TableMeta(
                        "names",
                        SchemaMode.MANAGED,
                        List.of(
                                column(ColumnType.STRING, false, "ru-x-icu"),
                                new AttributeMeta(
                                        "body",
                                        ColumnType.TEXT,
                                        -1,
                                        -1,
                                        -1,
                                        true,
                                        null,
                                        null,
                                        "C")),
                        List.of());

        List<String> rendered = DIALECT.ddl(new SchemaOperation.CreateTable(table));

        assertThat(rendered)
                .containsExactly(
                        "CREATE TABLE names (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, "
                                + "name varchar(50) COLLATE \"ru-x-icu\", "
                                + "body text COLLATE \"C\" NOT NULL)");
    }

    @Test
    @DisplayName("ADD COLUMN renders COLLATE, before NOT NULL")
    void addColumnRendersCollate() {
        assertThat(
                        DIALECT.ddl(
                                new SchemaOperation.AddColumn(
                                        "names", column(ColumnType.STRING, false, "ru-x-icu"))))
                .containsExactly(
                        "ALTER TABLE names ADD COLUMN name varchar(50) COLLATE \"ru-x-icu\"");
        assertThat(
                        DIALECT.ddl(
                                new SchemaOperation.AddColumn(
                                        "names", column(ColumnType.TEXT, true, "ru-x-icu"))))
                .containsExactly(
                        "ALTER TABLE names ADD COLUMN name text COLLATE \"ru-x-icu\" NOT NULL");
    }

    @Test
    @DisplayName("ALTER COLUMN TYPE renders COLLATE after the physical type")
    void alterColumnTypeRendersCollate() {
        assertThat(
                        DIALECT.ddl(
                                new SchemaOperation.AlterColumnLength(
                                        "names", column(ColumnType.STRING, false, "ru-x-icu"))))
                .containsExactly(
                        "ALTER TABLE names ALTER COLUMN name TYPE varchar(50) COLLATE \"ru-x-icu\"");
    }

    @Test
    @DisplayName("a double quote inside the collation name is doubled in every path")
    void quoteInsideTheNameIsDoubled() {
        AttributeMeta column = column(ColumnType.STRING, false, "a\"b");
        TableMeta table = new TableMeta("names", SchemaMode.MANAGED, List.of(column), List.of());

        assertThat(DIALECT.ddl(new SchemaOperation.CreateTable(table)))
                .singleElement()
                .asString()
                .contains("name varchar(50) COLLATE \"a\"\"b\"");
        assertThat(DIALECT.ddl(new SchemaOperation.AddColumn("names", column)))
                .containsExactly(
                        "ALTER TABLE names ADD COLUMN name varchar(50) COLLATE \"a\"\"b\"");
        assertThat(DIALECT.ddl(new SchemaOperation.AlterColumnLength("names", column)))
                .containsExactly(
                        "ALTER TABLE names ALTER COLUMN name TYPE varchar(50) COLLATE \"a\"\"b\"");
    }

    @Test
    @DisplayName("a column without a collation renders no COLLATE")
    void noCollationRendersNoCollate() {
        AttributeMeta column = column(ColumnType.STRING, false, null);
        TableMeta table = new TableMeta("names", SchemaMode.MANAGED, List.of(column), List.of());

        assertThat(DIALECT.ddl(new SchemaOperation.CreateTable(table)))
                .singleElement()
                .asString()
                .doesNotContain("COLLATE");
        assertThat(DIALECT.ddl(new SchemaOperation.AddColumn("names", column)))
                .containsExactly("ALTER TABLE names ADD COLUMN name varchar(50)");
        assertThat(DIALECT.ddl(new SchemaOperation.AlterColumnLength("names", column)))
                .containsExactly("ALTER TABLE names ALTER COLUMN name TYPE varchar(50)");
    }

    @Test
    @DisplayName(
            "the existence query counts only a collation with collencoding -1 or the database's own encoding")
    void existenceQueryIsRestrictedToUsableEncodings() throws SQLException {
        List<String> sql = new ArrayList<>();
        List<Object> bound = new ArrayList<>();
        ResultSet empty =
                (ResultSet)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {ResultSet.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "next" -> Boolean.FALSE;
                                            case "equals" -> proxy == args[0];
                                            case "hashCode" -> System.identityHashCode(proxy);
                                            case "toString" -> "EmptyResultSet";
                                            default -> null;
                                        });
        PreparedStatement statement =
                (PreparedStatement)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {PreparedStatement.class},
                                (proxy, method, args) -> {
                                    switch (method.getName()) {
                                        case "setString" -> bound.add(args[1]);
                                        case "executeQuery" -> {
                                            return empty;
                                        }
                                        case "equals" -> {
                                            return proxy == args[0];
                                        }
                                        case "hashCode" -> {
                                            return System.identityHashCode(proxy);
                                        }
                                        case "toString" -> {
                                            return "CollationExistsStatement";
                                        }
                                        default -> {}
                                    }
                                    return null;
                                });
        Connection connection =
                (Connection)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {Connection.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("prepareStatement")) {
                                        sql.add((String) args[0]);
                                        return statement;
                                    }
                                    return switch (method.getName()) {
                                        case "equals" -> proxy == args[0];
                                        case "hashCode" -> System.identityHashCode(proxy);
                                        case "toString" -> "CollationExistsConnection";
                                        default -> null;
                                    };
                                });

        boolean exists = DIALECT.collationExists(connection, "de_DE");

        assertThat(exists).isFalse();
        assertThat(bound).containsExactly("de_DE");
        assertThat(sql)
                .singleElement()
                .asString()
                .contains("FROM pg_catalog.pg_collation WHERE collname = ?")
                .contains("collencoding IN (-1, pg_char_to_encoding(getdatabaseencoding()))");
    }
}
