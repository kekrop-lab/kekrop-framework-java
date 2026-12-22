package org.kekrop.database.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.schema.SchemaOperation;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * Proves the PostgreSQL integration-test rig end-to-end ({@code DATABASE-IT-SUITES-2}): a real connection via {@link PostgresItExtension}, the
 * per-test schema reset actually taking effect, a plain-JDBC round-trip, and one {@link PostgresDialect}
 * -rendered {@code CREATE TABLE} executed against the live database.
 *
 * <p><b>Ordered on purpose.</b> {@link #createsATableThatMustNotSurviveToTheNextTest} and {@link
 * #schemaResetRemovedThePriorTestsTable} together are the one meaningful cross-test assertion this class
 * makes — that {@link PostgresItExtension} genuinely resets the schema between test methods, not just
 * within one. Every {@code @Test} gets a {@link Connection} in fresh-connect session state (borrowed per {@code
 * beforeEach} from the shared pool), so the ordering has to be pinned explicitly for that story to be observable at all.
 */
// Pins DATABASE-IT-SUITES-2
// Pins DATABASE-IT-FIXTURE-1
@ExtendWith(PostgresItExtension.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SmokeIT {

    // Set by createsATableThatMustNotSurviveToTheNextTest and checked first thing in
    // schemaResetRemovedThePriorTestsTable, so the latter's assertion is never vacuous: without
    // this
    // guard, running @Order(2) alone (a test-filter run) or a failed/skipped @Order(1) would leave
    // smoke_marker absent for a reason that has nothing to do with the schema reset, and the
    // "SELECT ... fails" assertion would pass just as green for the wrong reason.
    private static boolean markerTableCreated;

    @Test
    @Order(1)
    void createsATableThatMustNotSurviveToTheNextTest(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE smoke_marker (id int)");
            statement.execute("INSERT INTO smoke_marker (id) VALUES (1)");
        }
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT id FROM smoke_marker")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getInt("id")).isEqualTo(1);
        }
        markerTableCreated = true;
    }

    @Test
    @Order(2)
    void schemaResetRemovedThePriorTestsTable(Connection connection) {
        assertThat(markerTableCreated)
                .as("@Order(1) must have created smoke_marker: without it this test proves nothing")
                .isTrue();

        // A connection from a fresh beforeEach: if PostgresItExtension's
        // "DROP SCHEMA IF EXISTS public CASCADE; CREATE SCHEMA public;" reset genuinely ran, the
        // table
        // the previous test created is gone - querying it fails instead of returning stale data.
        assertThatThrownBy(
                        () -> {
                            try (Statement statement = connection.createStatement()) {
                                statement.executeQuery("SELECT id FROM smoke_marker");
                            }
                        })
                .isInstanceOf(SQLException.class);
    }

    @Test
    @Order(3)
    void plainJdbcRoundTripViaPreparedStatement(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE round_trip (id int PRIMARY KEY, label varchar(64))");
        }
        try (PreparedStatement insert =
                connection.prepareStatement("INSERT INTO round_trip (id, label) VALUES (?, ?)")) {
            insert.setInt(1, 42);
            insert.setString(2, "kekrop");
            assertThat(insert.executeUpdate()).isEqualTo(1);
        }
        try (PreparedStatement select =
                connection.prepareStatement("SELECT label FROM round_trip WHERE id = ?")) {
            select.setInt(1, 42);
            try (ResultSet rows = select.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString("label")).isEqualTo("kekrop");
            }
        }
    }

    @Test
    @Order(4)
    void dialectRenderedCreateTableExecutesAgainstTheLiveDatabase(Connection connection)
            throws SQLException {
        AttributeMeta nameAttribute =
                new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, true, null);
        TableMeta table =
                new TableMeta(
                        "dialect_table", SchemaMode.MANAGED, List.of(nameAttribute), List.of());
        PostgresDialect dialect = new PostgresDialect();
        List<String> ddl = dialect.ddl(new SchemaOperation.CreateTable(table));
        assertThat(ddl).hasSize(1);

        try (Statement statement = connection.createStatement()) {
            statement.execute(ddl.getFirst());
        }
        try (PreparedStatement insert =
                connection.prepareStatement("INSERT INTO dialect_table (name) VALUES (?)")) {
            insert.setString(1, "postgres-dialect");
            assertThat(insert.executeUpdate()).isEqualTo(1);
        }
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT id, name FROM dialect_table")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getLong("id")).isPositive();
            assertThat(rows.getString("name")).isEqualTo("postgres-dialect");
        }
    }
}
