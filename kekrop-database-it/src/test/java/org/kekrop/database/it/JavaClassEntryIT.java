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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.SchemaChange;
import org.kekrop.database.core.changelog.ChangeLog;
import org.kekrop.database.core.changelog.ChangeLogEntry;
import org.kekrop.database.core.changelog.ChangeLogRunner;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Live-database coverage of {@link ChangeLogEntry.JavaClassEntry} against real PostgreSQL (facts {@code DATABASE-CORE-JAVAENTRY-1} to {@code DATABASE-CORE-JAVAENTRY-6},
 * this Task's own Definition of Done): a string column holding numeric text is converted to a numeric
 * column by a Java-class change-log entry, with every row's own value preserved — proving the whole
 * round trip end to end (class loading, construction, the entry's own transaction) against a real
 * connection, never {@code kekrop-database-core}'s own in-memory fakes (that Bucket-A contract oracle is
 * {@code ChangeLogEntryJavaClassEntryTest}).
 */
@ExtendWith(PostgresItExtension.class)
class JavaClassEntryIT {

    private static final @NotNull PostgresDialect DIALECT = new PostgresDialect();

    /** The full resulting column shape {@code widget.quantity} converts to :
     * {@code affects.resultingType} widened from a bare {@link ColumnType} to a
     * full {@link AttributeMeta}, mirroring {@code ChangeLogOperation.ChangeType#to} exactly. */
    private static @NotNull AttributeMeta quantityResultingType() {
        return new AttributeMeta("quantity", ColumnType.INT, -1, -1, -1, false, null);
    }

    private static @NotNull KekropDatabaseConfig config() {
        return new KekropDatabaseConfig(
                "jdbc:postgresql://unused",
                null,
                null,
                PostgresDialect.NAME,
                "java-class-entry-it",
                "",
                1,
                true,
                SchemaChangesMode.AUTO);
    }

    /**
     * Converts {@code widget.quantity} from {@code varchar} (numeric text) to {@code integer} in place,
     * preserving every row's own value — the exact "mapping script" shape names as
     * the motivating case. Public, with a public no-arg constructor, exactly as {@link
     * ChangeLogEntry.JavaClassEntry} requires.
     */
    public static final class WidgetQuantityToIntegerConversion implements SchemaChange {

        @Override
        public void apply(@NotNull Connection connection) throws SQLException {
            try (Statement statement = connection.createStatement()) {
                statement.execute(
                        "ALTER TABLE widget ALTER COLUMN quantity TYPE integer USING quantity::integer");
            }
        }
    }

    /**
     * Partially applies a real effect (an {@code UPDATE} on an existing row), then fails with a genuine
     * SQL syntax error - proving the whole entry, DDL/DML included, is rolled back atomically against a
     * REAL PostgreSQL transaction, never merely the final failing statement.
     */
    public static final class PartiallyAppliesThenFailsConversion implements SchemaChange {

        @Override
        public void apply(@NotNull Connection connection) throws SQLException {
            try (Statement statement = connection.createStatement()) {
                statement.execute("UPDATE widget SET quantity = '999' WHERE id = 1");
                statement.execute("THIS IS NOT VALID SQL");
            }
        }
    }

    private static void createWidgetTableWithTextQuantities(@NotNull Connection connection)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE widget (id integer, quantity varchar(50))");
            statement.execute(
                    "INSERT INTO widget (id, quantity) VALUES (1, '10'), (2, '20'), (3, '30')");
        }
    }

    private static @NotNull String columnDataType(
            @NotNull Connection connection, @NotNull String table, @NotNull String column)
            throws SQLException {
        String sql =
                "SELECT data_type FROM information_schema.columns WHERE table_name = ? AND column_name = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            statement.setString(2, column);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).as("column %s.%s exists", table, column).isTrue();
                return rows.getString(1);
            }
        }
    }

    private static @NotNull List<@NotNull Integer> widgetQuantitiesOrderedById(
            @NotNull Connection connection) throws SQLException {
        List<Integer> quantities = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery("SELECT quantity FROM widget ORDER BY id")) {
            while (rows.next()) {
                quantities.add(rows.getInt(1));
            }
        }
        return quantities;
    }

    @Test
    void convertsAStringColumnHoldingNumericTextToAnIntegerColumnPreservingEveryRow(
            Connection connection) throws SQLException {
        createWidgetTableWithTextQuantities(connection);
        assertThat(columnDataType(connection, "widget", "quantity")).isEqualTo("character varying");

        ChangeLogEntry.JavaClassEntry.AffectedColumn affects =
                new ChangeLogEntry.JavaClassEntry.AffectedColumn(
                        "widget", "quantity", quantityResultingType());
        ChangeLogEntry entry =
                new ChangeLogEntry.JavaClassEntry(
                        "widget-quantity-to-integer",
                        "checksum-of-" + WidgetQuantityToIntegerConversion.class.getName(),
                        WidgetQuantityToIntegerConversion.class.getName(),
                        affects);
        ChangeLog changeLog =
                new ChangeLog("java-class-entry-it", List.of(), List.of(), List.of(entry));

        ChangeLogRunner.apply(DIALECT, connection, config(), changeLog);

        assertThat(columnDataType(connection, "widget", "quantity")).isEqualTo("integer");
        assertThat(widgetQuantitiesOrderedById(connection)).containsExactly(10, 20, 30);
    }

    @Test
    void aSecondOpenDoesNotReRunTheAlreadyAppliedJavaClassEntry(Connection connection)
            throws SQLException {
        createWidgetTableWithTextQuantities(connection);
        ChangeLogEntry.JavaClassEntry.AffectedColumn affects =
                new ChangeLogEntry.JavaClassEntry.AffectedColumn(
                        "widget", "quantity", quantityResultingType());
        ChangeLogEntry entry =
                new ChangeLogEntry.JavaClassEntry(
                        "widget-quantity-to-integer-idempotent",
                        "checksum-of-" + WidgetQuantityToIntegerConversion.class.getName(),
                        WidgetQuantityToIntegerConversion.class.getName(),
                        affects);
        ChangeLog changeLog =
                new ChangeLog("java-class-entry-it", List.of(), List.of(), List.of(entry));

        ChangeLogRunner.apply(DIALECT, connection, config(), changeLog);
        // A second call must not try to convert the column again - an already-integer column run
        // through
        // "USING quantity::integer" a second time would fail loudly (integer has no such cast
        // target
        // ambiguity here, but re-running would still be wrong): the id-keyed idempotency in
        // ChangeLogRunner must recognize this entry as already applied and skip it entirely.
        ChangeLogRunner.apply(DIALECT, connection, config(), changeLog);

        assertThat(columnDataType(connection, "widget", "quantity")).isEqualTo("integer");
        assertThat(widgetQuantitiesOrderedById(connection)).containsExactly(10, 20, 30);
    }

    @Test
    void aFailingJavaClassEntryIsFullyRolledBackAgainstRealPostgresAndCanBeResumedAfterAFix(
            @NotNull Connection connection) throws SQLException {
        createWidgetTableWithTextQuantities(connection);
        ChangeLogEntry.JavaClassEntry.AffectedColumn affects =
                new ChangeLogEntry.JavaClassEntry.AffectedColumn(
                        "widget", "quantity", quantityResultingType());
        ChangeLogEntry failingEntry =
                new ChangeLogEntry.JavaClassEntry(
                        "widget-quantity-fix-resume",
                        "checksum-of-" + PartiallyAppliesThenFailsConversion.class.getName(),
                        PartiallyAppliesThenFailsConversion.class.getName(),
                        affects);
        ChangeLog failingChangeLog =
                new ChangeLog("java-class-entry-it", List.of(), List.of(), List.of(failingEntry));

        assertThatThrownBy(() ->
                        ChangeLogRunner.apply(DIALECT, connection, config(), failingChangeLog))
                .isInstanceOf(RuntimeException.class);

        // Not only did the syntax-error statement never take effect - the UPDATE that ran
        // successfully
        // just before it, in the SAME transaction, was rolled back too: the whole entry is atomic
        // against
        // a real PostgreSQL connection, not merely its final statement.
        assertThat(widgetQuantitiesOrderedById(connection)).containsExactly(10, 20, 30);
        assertThat(columnDataType(connection, "widget", "quantity")).isEqualTo("character varying");

        // Resume: the SAME entry id, now backed by the working conversion - nothing was ever
        // recorded
        // under this id, so a redeploy after fixing the bug picks up exactly where the failed
        // attempt
        // left off ('s own per-entry resume guarantee).
        ChangeLogEntry fixedEntry =
                new ChangeLogEntry.JavaClassEntry(
                        "widget-quantity-fix-resume",
                        "checksum-of-" + WidgetQuantityToIntegerConversion.class.getName(),
                        WidgetQuantityToIntegerConversion.class.getName(),
                        affects);
        ChangeLog fixedChangeLog =
                new ChangeLog("java-class-entry-it", List.of(), List.of(), List.of(fixedEntry));

        ChangeLogRunner.apply(DIALECT, connection, config(), fixedChangeLog);

        assertThat(columnDataType(connection, "widget", "quantity")).isEqualTo("integer");
        assertThat(widgetQuantitiesOrderedById(connection)).containsExactly(10, 20, 30);
    }
}
