package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;

// Pins DATABASE-CORE-ENUMCHECK-1, DATABASE-CORE-ENUMCHECK-2.
/**
 * Bucket-A contract oracle for {@link EnumColumnValidator}: the
 * one-{@code SELECT DISTINCT}-per-enum-column shape, all-offending-values reporting, the {@code MANAGED}/
 * {@code MANUAL} indifference, the addressed query-failure wrapping, and the "no ENUM attribute issues no
 * query at all" absence case. Runs through the package-private {@link
 * EnumColumnValidator#validate(java.sql.Connection, KekropDatabaseConfig, List)} test seam — an explicit
 * desired-table list, bypassing {@code EntityRegistry} (precedent: {@link SchemaReconciler}'s own
 * package-private {@code desiredTables} overload). {@link FakeQueryConnection} supplies canned {@code
 * SELECT DISTINCT} results/failures and records every SQL text actually run — the recorded calls ARE
 * what these tests assert against.
 */
@DisplayName("EnumColumnValidator contract")
class EnumColumnValidatorTest {

    private enum Status {
        ACTIVE,
        DELETED
    }

    private static @NotNull KekropDatabaseConfig config(@NotNull String prefix) {
        return new KekropDatabaseConfig(
                "jdbc:x", null, null, null, "test", prefix, 10, true, SchemaChangesMode.AUTO);
    }

    private static @NotNull TableMeta table(
            @NotNull String name,
            @NotNull SchemaMode schemaMode,
            @NotNull List<@NotNull AttributeMeta> attributes) {
        return new TableMeta(name, schemaMode, attributes, List.of());
    }

    private static @NotNull AttributeMeta enumAttr(
            @NotNull String name, @NotNull Class<? extends Enum<?>> enumClass) {
        return new AttributeMeta(name, ColumnType.ENUM, 255, -1, -1, false, null, enumClass);
    }

    private static @NotNull AttributeMeta stringAttr(@NotNull String name) {
        return new AttributeMeta(name, ColumnType.STRING, 255, -1, -1, false, null);
    }

    private static @NotNull String distinctSql(
            @NotNull String physicalName, @NotNull String column) {
        return "SELECT DISTINCT "
                + column
                + " FROM "
                + physicalName
                + " WHERE "
                + column
                + " IS NOT NULL";
    }

    @Test
    @DisplayName("a column holding only known constants passes")
    void cleanColumnPasses() {
        FakeQueryConnection connection = new FakeQueryConnection();
        String sql = distinctSql("kekrop_users", "status");
        connection.respond(sql, List.of("ACTIVE", "DELETED"));

        TableMeta users =
                table("users", SchemaMode.MANAGED, List.of(enumAttr("status", Status.class)));

        EnumColumnValidator.validate(connection.asConnection(), config("kekrop_"), List.of(users));

        assertThat(connection.executedSql()).containsExactly(sql);
    }

    @Test
    @DisplayName(
            "a column holding one unknown value aborts with an addressed message naming the table, "
                    + "column, offending value and known constants")
    void oneUnknownValueAborts() {
        FakeQueryConnection connection = new FakeQueryConnection();
        String sql = distinctSql("kekrop_users", "status");
        connection.respond(sql, List.of("ACTIVE", "RETIRED"));

        TableMeta users =
                table("users", SchemaMode.MANAGED, List.of(enumAttr("status", Status.class)));

        assertThatThrownBy(() ->
                        EnumColumnValidator.validate(
                                connection.asConnection(), config("kekrop_"), List.of(users)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("kekrop_users")
                .hasMessageContaining("status")
                .hasMessageContaining("RETIRED")
                .hasMessageContaining(Status.class.getName())
                .hasMessageContaining(Arrays.toString(Status.values()));
    }

    @Test
    @DisplayName("a column holding several unknown values names all of them, not just the first")
    void severalUnknownValuesAreAllNamed() {
        FakeQueryConnection connection = new FakeQueryConnection();
        String sql = distinctSql("kekrop_users", "status");
        connection.respond(sql, List.of("ACTIVE", "RETIRED", "BANNED"));

        TableMeta users =
                table("users", SchemaMode.MANAGED, List.of(enumAttr("status", Status.class)));

        assertThatThrownBy(() ->
                        EnumColumnValidator.validate(
                                connection.asConnection(), config("kekrop_"), List.of(users)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("RETIRED")
                .hasMessageContaining("BANNED");
    }

    @Test
    @DisplayName(
            "a NULL-only column passes: the query runs (WHERE ... IS NOT NULL) and returns no rows")
    void nullOnlyColumnPasses() {
        FakeQueryConnection connection = new FakeQueryConnection();
        String sql = distinctSql("kekrop_users", "status");
        connection.respond(sql, List.of());

        TableMeta users =
                table("users", SchemaMode.MANAGED, List.of(enumAttr("status", Status.class)));

        EnumColumnValidator.validate(connection.asConnection(), config("kekrop_"), List.of(users));

        assertThat(connection.executedSql()).containsExactly(sql);
    }

    @Test
    @DisplayName("an entity with no ENUM attribute issues no query at all")
    void noEnumAttributeIssuesNoQuery() {
        FakeQueryConnection connection = new FakeQueryConnection();

        TableMeta users = table("users", SchemaMode.MANAGED, List.of(stringAttr("name")));

        EnumColumnValidator.validate(connection.asConnection(), config("kekrop_"), List.of(users));

        assertThat(connection.executedSql()).isEmpty();
    }

    @Test
    @DisplayName(
            "runs for a MANUAL table exactly like a MANAGED one — the check is about data, not DDL "
                    + "ownership")
    void runsForManualTableToo() {
        FakeQueryConnection connection = new FakeQueryConnection();
        String sql = distinctSql("kekrop_legacy_users", "status");
        connection.respond(sql, List.of("RETIRED"));

        TableMeta legacyUsers =
                table("legacy_users", SchemaMode.MANUAL, List.of(enumAttr("status", Status.class)));

        assertThatThrownBy(() ->
                        EnumColumnValidator.validate(
                                connection.asConnection(), config("kekrop_"), List.of(legacyUsers)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("kekrop_legacy_users")
                .hasMessageContaining("RETIRED");
    }

    @Test
    @DisplayName(
            "a query failure (e.g. a MANUAL table whose physical table does not exist) is reported "
                    + "with an addressed message naming the table and column, never as a raw SQL error")
    void queryFailureIsReportedAddressed() {
        FakeQueryConnection connection = new FakeQueryConnection();
        String sql = distinctSql("kekrop_legacy_users", "status");
        SQLException rawFailure =
                new SQLException("relation \"kekrop_legacy_users\" does not exist");
        connection.failOn(sql, rawFailure);

        TableMeta legacyUsers =
                table("legacy_users", SchemaMode.MANUAL, List.of(enumAttr("status", Status.class)));

        assertThatThrownBy(() ->
                        EnumColumnValidator.validate(
                                connection.asConnection(), config("kekrop_"), List.of(legacyUsers)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("kekrop_legacy_users")
                .hasMessageContaining("status")
                .hasCause(rawFailure);
    }

    @Test
    @DisplayName(
            "one SELECT DISTINCT per enum column across several tables, never a combined/row-by-row "
                    + "walk")
    void oneQueryPerEnumColumnAcrossTables() {
        FakeQueryConnection connection = new FakeQueryConnection();
        String usersSql = distinctSql("kekrop_users", "status");
        String ordersSql = distinctSql("kekrop_orders", "state");
        connection.respond(usersSql, List.of("ACTIVE"));
        connection.respond(ordersSql, List.of("DELETED"));

        TableMeta users =
                table("users", SchemaMode.MANAGED, List.of(enumAttr("status", Status.class)));
        TableMeta orders =
                table("orders", SchemaMode.MANAGED, List.of(enumAttr("state", Status.class)));

        EnumColumnValidator.validate(
                connection.asConnection(), config("kekrop_"), List.of(users, orders));

        assertThat(connection.executedSql()).containsExactlyInAnyOrder(usersSql, ordersSql);
    }

    @Test
    @DisplayName(
            "an ENUM attribute carrying no enumClass is a KekropDatabaseException naming the broken "
                    + "registrar contract, and no query is issued")
    void enumAttributeWithoutAnEnumClassIsAddressedAndIssuesNoQuery() {
        FakeQueryConnection connection = new FakeQueryConnection();
        AttributeMeta broken =
                new AttributeMeta("status", ColumnType.ENUM, 255, -1, -1, false, null);
        TableMeta users = table("users", SchemaMode.MANAGED, List.of(broken));

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        EnumColumnValidator.validate(
                                connection.asConnection(), config("kekrop_"), List.of(users)))
                .isInstanceOf(org.kekrop.database.KekropDatabaseException.class)
                .hasMessageContaining("status")
                .hasMessageContaining("kekrop_users")
                .hasMessageContaining("registrar");
        assertThat(connection.executedSql()).isEmpty();
    }
}
