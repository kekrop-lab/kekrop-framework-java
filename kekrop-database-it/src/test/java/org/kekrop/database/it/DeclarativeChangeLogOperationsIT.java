package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
 * Live-database coverage of the declarative {@link ChangeLogOperation} kinds, rendered by
 * {@link PostgresDialect} and applied via {@link ChangeLogEntry.Declarative}/{@link ChangeLogRunner}
 * against real PostgreSQL, over tables that already hold rows — the Task's own "data is preserved where
 * the operation promises it" oracle. Real SQL-text rendering is {@code PostgresDialectTest}'s job; this
 * suite proves the rendered DDL actually runs, in order, inside the entry's own transaction, and that the
 * rows survive exactly the way each operation promises.
 */
@ExtendWith(PostgresItExtension.class)
class DeclarativeChangeLogOperationsIT {

    private static final @NotNull PostgresDialect DIALECT = new PostgresDialect();

    private static @NotNull KekropDatabaseConfig config() {
        return new KekropDatabaseConfig(
                "jdbc:postgresql://unused",
                null,
                null,
                PostgresDialect.NAME,
                "declarative-changelog-it",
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

    /** Applies one {@link ChangeLogOperation} as a single change-log entry — the table already created and
     * seeded by the test itself makes the very first {@link ChangeLogRunner#apply} call non-baseline
     * (only baselines a genuinely empty database), so the entry's own DDL genuinely runs. */
    private static void applyOperation(
            @NotNull Connection connection,
            @NotNull String id,
            @NotNull ChangeLogOperation operation) {
        ChangeLogEntry entry = new ChangeLogEntry.Declarative(id, "c-" + id, operation);
        ChangeLogRunner.apply(
                DIALECT,
                connection,
                config(),
                new ChangeLog("declarative-changelog-it", List.of(), List.of(), List.of(entry)));
    }

    private static boolean tableExists(@NotNull Connection connection, @NotNull String tableName)
            throws SQLException {
        String sql = "SELECT 1 FROM pg_catalog.pg_class WHERE relname = ? AND relkind = 'r'";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static boolean columnExists(
            @NotNull Connection connection, @NotNull String tableName, @NotNull String columnName)
            throws SQLException {
        String sql =
                "SELECT 1 FROM information_schema.columns WHERE table_name = ? AND column_name = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            statement.setString(2, columnName);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    @Test
    void renameColumnPreservesEveryRowsValueUnderTheNewName(Connection connection)
            throws SQLException {
        execute(connection, "CREATE TABLE app_re_col (id int, name text)");
        execute(connection, "INSERT INTO app_re_col VALUES (1, 'alice'), (2, 'bob')");

        applyOperation(
                connection,
                "rename-name",
                new ChangeLogOperation.RenameColumn("app_re_col", "name", "full_name"));

        assertThat(columnExists(connection, "app_re_col", "name")).isFalse();
        assertThat(columnExists(connection, "app_re_col", "full_name")).isTrue();
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT id, full_name FROM app_re_col ORDER BY id")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getInt("id")).isEqualTo(1);
            assertThat(rows.getString("full_name")).isEqualTo("alice");
            assertThat(rows.next()).isTrue();
            assertThat(rows.getInt("id")).isEqualTo(2);
            assertThat(rows.getString("full_name")).isEqualTo("bob");
            assertThat(rows.next()).isFalse();
        }
    }

    @Test
    void renameTablePreservesEveryRowUnderTheNewName(Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE app_re_tbl_old (id int)");
        execute(connection, "INSERT INTO app_re_tbl_old VALUES (1), (2), (3)");

        applyOperation(
                connection,
                "rename-table",
                new ChangeLogOperation.RenameTable("app_re_tbl_old", "app_re_tbl_new"));

        assertThat(tableExists(connection, "app_re_tbl_old")).isFalse();
        assertThat(tableExists(connection, "app_re_tbl_new")).isTrue();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM app_re_tbl_new")) {
            rows.next();
            assertThat(rows.getInt(1)).isEqualTo(3);
        }
    }

    @Test
    void dropColumnRemovesOnlyTheDroppedColumnAndKeepsEveryRow(Connection connection)
            throws SQLException {
        execute(connection, "CREATE TABLE app_drop_col (id int, legacy text)");
        execute(connection, "INSERT INTO app_drop_col VALUES (1, 'x'), (2, 'y')");

        applyOperation(
                connection,
                "drop-legacy",
                new ChangeLogOperation.DropColumn("app_drop_col", "legacy"));

        assertThat(columnExists(connection, "app_drop_col", "legacy")).isFalse();
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery("SELECT id FROM app_drop_col ORDER BY id")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getInt("id")).isEqualTo(1);
            assertThat(rows.next()).isTrue();
            assertThat(rows.getInt("id")).isEqualTo(2);
            assertThat(rows.next()).isFalse();
        }
    }

    @Test
    void dropTableRemovesExactlyThatTable(Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE app_drop_tbl (id int)");
        execute(connection, "CREATE TABLE app_drop_tbl_sibling (id int)");
        execute(connection, "INSERT INTO app_drop_tbl_sibling VALUES (1)");

        applyOperation(connection, "drop-table", new ChangeLogOperation.DropTable("app_drop_tbl"));

        assertThat(tableExists(connection, "app_drop_tbl")).isFalse();
        assertThat(tableExists(connection, "app_drop_tbl_sibling"))
                .as(
                        "only the named table is dropped - no CASCADE, no side effect on an unrelated table")
                .isTrue();
    }

    @Test
    void addColumnWithAConstantFillBackfillsEveryExistingRowThenTightensToNotNull(
            Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE app_add_col (id int)");
        execute(connection, "INSERT INTO app_add_col VALUES (1), (2)");
        AttributeMeta score = new AttributeMeta("score", ColumnType.LONG, -1, -1, -1, true, null);

        applyOperation(
                connection,
                "add-score",
                new ChangeLogOperation.AddColumn(
                        "app_add_col", score, new ChangeLogOperation.Fill.Constant(5L)));

        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery("SELECT id, score FROM app_add_col ORDER BY id")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getLong("score")).isEqualTo(5L);
            assertThat(rows.next()).isTrue();
            assertThat(rows.getLong("score")).isEqualTo(5L);
        }
        // The final SetNotNull step of the triple actually landed - a NULL insert now fails.
        assertThatThrownBy(() -> execute(connection, "INSERT INTO app_add_col (id) VALUES (3)"))
                .as("score is NOT NULL with no default - an insert naming only id must now fail")
                .isInstanceOf(SQLException.class);
    }

    /** Adds a NOT NULL column of {@code type} with a constant fill to a table holding three rows. */
    private static void addConstantFilledColumn(
            @NotNull Connection connection,
            @NotNull String table,
            @NotNull ColumnType type,
            int length,
            @NotNull Object constant)
            throws SQLException {
        execute(connection, "CREATE TABLE " + table + " (id int)");
        execute(connection, "INSERT INTO " + table + " VALUES (1), (2), (3)");
        AttributeMeta column = new AttributeMeta("filled", type, length, -1, -1, true, null);

        applyOperation(
                connection,
                "add-filled-" + table,
                new ChangeLogOperation.AddColumn(
                        table, column, new ChangeLogOperation.Fill.Constant(constant)));
    }

    private static @NotNull <T> List<T> readFilled(
            @NotNull Connection connection, @NotNull String table, @NotNull Class<T> type)
            throws SQLException {
        List<T> values = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery("SELECT filled FROM " + table + " ORDER BY id")) {
            while (rows.next()) {
                values.add(rows.getObject("filled", type));
            }
        }
        return values;
    }

    private static void assertFilledColumnIsNotNullOfType(
            @NotNull Connection connection, @NotNull String table, @NotNull String expectedType)
            throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT format_type(atttypid, atttypmod) AS t, attnotnull AS not_null FROM pg_attribute "
                                        + "WHERE attrelid = '"
                                        + table
                                        + "'::regclass AND attname = 'filled'")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString("t")).isEqualTo(expectedType);
            assertThat(rows.getBoolean("not_null"))
                    .as("filled is NOT NULL in the catalog")
                    .isTrue();
        }
        assertThatThrownBy(() -> execute(connection, "INSERT INTO " + table + " (id) VALUES (99)"))
                .as("filled is NOT NULL with no default - an insert naming only id must now fail")
                .isInstanceOf(SQLException.class);
    }

    @Test
    void addColumnWithAnIntConstantFillBackfillsEveryExistingRowTypedAndEndsNotNull(
            Connection connection) throws SQLException {
        addConstantFilledColumn(connection, "app_fill_int", ColumnType.INT, -1, 2_147_483_647);

        assertThat(readFilled(connection, "app_fill_int", Integer.class))
                .containsExactly(2_147_483_647, 2_147_483_647, 2_147_483_647);
        assertFilledColumnIsNotNullOfType(connection, "app_fill_int", "integer");
    }

    @Test
    void addColumnWithABoolFalseConstantFillBackfillsEveryExistingRowAsFalseAndEndsNotNull(
            Connection connection) throws SQLException {
        addConstantFilledColumn(connection, "app_fill_bool", ColumnType.BOOL, -1, false);

        assertThat(readFilled(connection, "app_fill_bool", Boolean.class))
                .containsExactly(false, false, false);
        assertFilledColumnIsNotNullOfType(connection, "app_fill_bool", "boolean");
    }

    @Test
    void addColumnWithABoolTrueConstantFillBackfillsEveryExistingRowAsTrueAndEndsNotNull(
            Connection connection) throws SQLException {
        addConstantFilledColumn(connection, "app_fill_bool_true", ColumnType.BOOL, -1, true);

        assertThat(readFilled(connection, "app_fill_bool_true", Boolean.class))
                .containsExactly(true, true, true);
        assertFilledColumnIsNotNullOfType(connection, "app_fill_bool_true", "boolean");
    }

    @Test
    void
            addColumnWithAStringConstantFillHoldingAQuoteAndABackslashBackfillsEveryExistingRowVerbatim(
                    Connection connection) throws SQLException {
        String value = "it's a back\\slash \\' and ''";
        addConstantFilledColumn(connection, "app_fill_string", ColumnType.STRING, 64, value);

        assertThat(readFilled(connection, "app_fill_string", String.class))
                .containsExactly(value, value, value);
        assertFilledColumnIsNotNullOfType(connection, "app_fill_string", "character varying(64)");
    }

    @Test
    void addColumnWithATextConstantFillHoldingAQuoteAndABackslashBackfillsEveryExistingRowVerbatim(
            Connection connection) throws SQLException {
        String value = "it's a back\\slash \\' and ''";
        addConstantFilledColumn(connection, "app_fill_text", ColumnType.TEXT, -1, value);

        assertThat(readFilled(connection, "app_fill_text", String.class))
                .containsExactly(value, value, value);
        assertFilledColumnIsNotNullOfType(connection, "app_fill_text", "text");
    }

    @Test
    void addColumnWithAUuidConstantFillBackfillsEveryExistingRowWithThatNativeUuidAndEndsNotNull(
            Connection connection) throws SQLException {
        UUID value = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        addConstantFilledColumn(connection, "app_fill_uuid", ColumnType.UUID, -1, value);

        assertThat(readFilled(connection, "app_fill_uuid", UUID.class))
                .containsExactly(value, value, value);
        assertFilledColumnIsNotNullOfType(connection, "app_fill_uuid", "uuid");
    }

    @Test
    void addColumnWithARandomUuidFillGivesEveryExistingRowItsOwnDistinctValue(Connection connection)
            throws SQLException {
        execute(connection, "CREATE TABLE app_add_uuid (id int)");
        execute(connection, "INSERT INTO app_add_uuid VALUES (1), (2)");
        AttributeMeta publicId =
                new AttributeMeta("public_id", ColumnType.STRING, 36, -1, -1, true, null);

        applyOperation(
                connection,
                "add-public-id",
                new ChangeLogOperation.AddColumn(
                        "app_add_uuid", publicId, new ChangeLogOperation.Fill.RandomUuid()));

        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery("SELECT public_id FROM app_add_uuid ORDER BY id")) {
            assertThat(rows.next()).isTrue();
            String first = rows.getString("public_id");
            assertThat(rows.next()).isTrue();
            String second = rows.getString("public_id");
            assertThat(first).isNotNull().hasSize(36).isNotEqualTo(second);
            assertThat(second).isNotNull().hasSize(36);
        }
    }

    // Pins DATABASE-CORE-DECLARATIVE-3, DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-DDL-20.
    @Test
    void
            addColumnWithARandomUuidFillOnAUuidColumnGivesEveryExistingRowItsOwnNativeUuidAndEndsNotNull(
                    Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE app_add_uuid_native (id int)");
        execute(connection, "INSERT INTO app_add_uuid_native VALUES (1), (2), (3), (4)");
        AttributeMeta publicId =
                new AttributeMeta("public_id", ColumnType.UUID, -1, -1, -1, true, null);

        applyOperation(
                connection,
                "add-native-public-id",
                new ChangeLogOperation.AddColumn(
                        "app_add_uuid_native", publicId, new ChangeLogOperation.Fill.RandomUuid()));

        List<UUID> values = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT public_id FROM app_add_uuid_native ORDER BY id")) {
            while (rows.next()) {
                values.add(rows.getObject("public_id", UUID.class));
            }
        }
        assertThat(values).hasSize(4).doesNotContainNull().doesNotHaveDuplicates();
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT format_type(atttypid, atttypmod) AS t, attnotnull AS not_null FROM pg_attribute "
                                        + "WHERE attrelid = 'app_add_uuid_native'::regclass AND attname = 'public_id'")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString("t")).isEqualTo("uuid");
            assertThat(rows.getBoolean("not_null")).isTrue();
        }
        assertThatThrownBy(() ->
                        execute(connection, "INSERT INTO app_add_uuid_native (id) VALUES (5)"))
                .as(
                        "public_id is NOT NULL with no default - an insert naming only id must now fail")
                .isInstanceOf(SQLException.class);
    }

    @Test
    void changeTypeWideningPreservesTheExistingValueVerbatim(Connection connection)
            throws SQLException {
        execute(connection, "CREATE TABLE app_change_type_w (id int, code varchar(5))");
        execute(connection, "INSERT INTO app_change_type_w VALUES (1, 'ab')");
        AttributeMeta widened =
                new AttributeMeta("code", ColumnType.STRING, 20, -1, -1, true, null);

        applyOperation(
                connection,
                "widen-code",
                new ChangeLogOperation.ChangeType(
                        "app_change_type_w", "code", widened, "code::varchar(20)"));

        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery("SELECT code FROM app_change_type_w WHERE id = 1")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString("code")).isEqualTo("ab");
        }
    }

    // Pins DATABASE-CORE-RECONCILE-24.
    @Test
    void changeTypeFromTextToJsonbConvertsTheExistingValueThroughTheAuthoredUsingExpression(
            Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE app_change_type_j (id int, doc text)");
        execute(connection, "INSERT INTO app_change_type_j VALUES (1, '{\"a\": 1}')");
        AttributeMeta jsonb = new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, true, null);

        applyOperation(
                connection,
                "text-to-jsonb",
                new ChangeLogOperation.ChangeType("app_change_type_j", "doc", jsonb, "doc::jsonb"));

        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT format_type(atttypid, atttypmod) AS t, "
                                        + "(SELECT doc ->> 'a' FROM app_change_type_j WHERE id = 1) AS a "
                                        + "FROM pg_attribute WHERE attrelid = 'app_change_type_j'::regclass "
                                        + "AND attname = 'doc'")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString("t")).isEqualTo("jsonb");
            assertThat(rows.getString("a")).isEqualTo("1");
        }
    }

    @Test
    void changeTypeNarrowingAppliesTheAuthoredUsingExpressionToValuesThatDoNotFit(
            Connection connection) throws SQLException {
        execute(connection, "CREATE TABLE app_change_type_n (id int, code varchar(20))");
        execute(connection, "INSERT INTO app_change_type_n VALUES (1, 'abcdefghij')");
        AttributeMeta narrowed =
                new AttributeMeta("code", ColumnType.STRING, 5, -1, -1, true, null);

        applyOperation(
                connection,
                "narrow-code",
                new ChangeLogOperation.ChangeType(
                        "app_change_type_n", "code", narrowed, "left(code, 5)"));

        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery("SELECT code FROM app_change_type_n WHERE id = 1")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getString("code"))
                    .as(
                            "the user-authored using expression, not the framework, decided how the "
                                    + "too-long value was truncated")
                    .isEqualTo("abcde");
        }
    }
}
