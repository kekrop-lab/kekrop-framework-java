package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.core.changelog.ChangeLog;
import org.kekrop.database.core.changelog.ChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogOperation;
import org.kekrop.database.core.changelog.ChangeLogRunner;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-database proof that a change-log entry over a collated column leaves the column with its
 * declared collation right after the entry runs, before any reconciliation: a {@code change-type} entry
 * carrying a collation renders {@code COLLATE} (PostgreSQL resets a column's collation to the default
 * when an {@code ALTER COLUMN ... TYPE} names none), and an {@code add-column} entry with a collation
 * creates the column collated.
 */
@ExtendWith(PostgresItExtension.class)
class ChangeLogCollationIT {

    private static final @NotNull PostgresDialect DIALECT = new PostgresDialect();

    private static @NotNull KekropDatabaseConfig config() {
        return new KekropDatabaseConfig(
                "jdbc:postgresql://unused",
                null,
                null,
                PostgresDialect.NAME,
                "changelog-collation-it",
                "",
                1,
                true,
                SchemaChangesMode.AUTO);
    }

    private static void execute(@NotNull Connection connection, @NotNull String sql)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    /** Applies one operation as a single entry over a table the test created itself (never a baseline). */
    private static void applyOperation(
            @NotNull Connection connection,
            @NotNull String id,
            @NotNull ChangeLogOperation operation) {
        ChangeLogEntry entry = new ChangeLogEntry.Declarative(id, "c-" + id, operation);
        ChangeLogRunner.apply(
                DIALECT,
                connection,
                config(),
                new ChangeLog("changelog-collation-it", List.of(), List.of(), List.of(entry)));
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-8, DATABASE-POSTGRES-COLLATION-1, DATABASE-HANDLER-YAML-5.
    @Test
    void changeTypeOverACollatedColumnKeepsTheDeclaredCollationRightAfterTheEntry(
            Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE app_cl_keep (id int, code varchar(5) COLLATE \"C\")");
        execute(connection, "INSERT INTO app_cl_keep VALUES (1, 'ab')");
        AttributeMeta widened = ColumnCollationSupport.stringColumn("code", 20, "C");

        applyOperation(
                connection,
                "widen-code",
                new ChangeLogOperation.ChangeType(
                        "app_cl_keep", "code", widened, "code::varchar(20)"));

        assertThat(ColumnCollationSupport.actualColumnCollation(connection, "app_cl_keep", "code"))
                .as(
                        "the column keeps its declared collation right after the entry, no reconciliation")
                .isEqualTo("C");
        assertThat(readSingleString(connection, "SELECT code FROM app_cl_keep WHERE id = 1"))
                .as("the value survives the retype")
                .isEqualTo("ab");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-8, DATABASE-POSTGRES-COLLATION-1.
    @Test
    void changeTypeToACollatedShapeGivesAPlainColumnTheDeclaredCollation(Connection connection)
            throws SQLException {
        execute(connection, "CREATE TABLE app_cl_gain (id int, note text)");
        execute(connection, "INSERT INTO app_cl_gain VALUES (1, 'x')");
        AttributeMeta collated = ColumnCollationSupport.stringColumn("note", 40, "C");

        applyOperation(
                connection,
                "collate-note",
                new ChangeLogOperation.ChangeType(
                        "app_cl_gain", "note", collated, "note::varchar(40)"));

        assertThat(ColumnCollationSupport.actualColumnCollation(connection, "app_cl_gain", "note"))
                .isEqualTo("C");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-8.
    @Test
    void changeTypeToAShapeWithNoCollationRendersNoCollateAndTheColumnTakesTheDefault(
            Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE app_cl_none (id int, code varchar(5) COLLATE \"C\")");
        AttributeMeta plain = ColumnCollationSupport.stringColumn("code", 20, null);

        applyOperation(
                connection,
                "plain-code",
                new ChangeLogOperation.ChangeType(
                        "app_cl_none", "code", plain, "code::varchar(20)"));

        assertThat(ColumnCollationSupport.actualColumnCollation(connection, "app_cl_none", "code"))
                .as("no declared collation: no COLLATE clause, the column takes the default")
                .isEqualTo("default");
    }

    // Pins DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-COLLATION-1.
    @Test
    void addColumnWithACollationCreatesTheColumnCollatedAndFilledOverExistingRows(
            Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE app_cl_add (id int)");
        execute(connection, "INSERT INTO app_cl_add VALUES (1), (2)");
        AttributeMeta label =
                new AttributeMeta("label", ColumnType.STRING, 30, -1, -1, true, null, null, "C");

        applyOperation(
                connection,
                "add-label",
                new ChangeLogOperation.AddColumn(
                        "app_cl_add", label, new ChangeLogOperation.Fill.Constant("none")));

        assertThat(ColumnCollationSupport.actualColumnCollation(connection, "app_cl_add", "label"))
                .isEqualTo("C");
        assertThat(readSingleString(connection, "SELECT label FROM app_cl_add WHERE id = 2"))
                .isEqualTo("none");
    }

    private static @NotNull String readSingleString(
            @NotNull Connection connection, @NotNull String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getString(1);
        }
    }
}
