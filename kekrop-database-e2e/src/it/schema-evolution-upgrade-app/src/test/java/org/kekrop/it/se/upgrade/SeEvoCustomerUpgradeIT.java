package org.kekrop.it.se.upgrade;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The standing end-to-end oracle for a REAL schema-evolution upgrade against a
 * real PostgreSQL: {@code se_evo_customer}'s own baked change-log history (v1 -&gt; v2 rename-column -&gt;
 * v3 add-column with {@code fill: random-uuid}, sealed for real via the offline {@code
 * kekrop:seal-schema-changes} run recorded in {@link SeEvoCustomer}'s own Javadoc) applies against a
 * database that already holds data from BEFORE this change log ever existed — never a baseline, since a
 * real (raw-SQL) table already exists under the prefix before {@code open(...)} ever runs.
 */
@ExtendWith(SchemaResetExtension.class)
class SeEvoCustomerUpgradeIT {

    /**
     * Scenario: a database pre-populated with the {@code v1} shape (plain {@code name}, no {@code
     * loyalty_code}) is opened with the artifact whose own change-log head is {@code v3}. The framework
     * applies {@code v2} (rename {@code name -> full_name}) then {@code v3} (add {@code loyalty_code},
     * backfilled per row via {@code random-uuid}) for real — never a baseline (a framework table already
     * exists) — preserving every pre-existing row.
     */
    // Pins DATABASE-E2E-EVOLUTION-4
    @Test
    void realUpgradeAcrossTwoSealedReleasesRenamesAndAddsAColumnPreservingExistingRows(
            @NotNull Connection rawConnection) throws SQLException {
        String table = SeEvoDatabaseConfigs.customerPhysicalTableName();
        seedV1Shape(rawConnection, table, "Alice", "Bob");

        long aliceId;
        long bobId;
        try (Statement statement = rawConnection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT id, name FROM " + table + " ORDER BY name")) {
            assertThat(rs.next()).isTrue();
            aliceId = rs.getLong("id");
            assertThat(rs.getString("name")).isEqualTo("Alice");
            assertThat(rs.next()).isTrue();
            bobId = rs.getLong("id");
            assertThat(rs.getString("name")).isEqualTo("Bob");
        }

        try (KekropDatabase db = KekropDatabase.open(SeEvoDatabaseConfigs.strict())) {
            KekropTableController<SeEvoCustomer> controller = db.table(SeEvoCustomer.class);

            SeEvoCustomer alice = controller.get(aliceId).orElseThrow();
            assertThat(alice.getFullName()).isEqualTo("Alice");
            assertThat(alice.getLoyaltyCode()).isNotBlank();

            SeEvoCustomer bob = controller.get(bobId).orElseThrow();
            assertThat(bob.getFullName()).isEqualTo("Bob");
            assertThat(bob.getLoyaltyCode()).isNotBlank();

            assertThat(alice.getLoyaltyCode()).isNotEqualTo(bob.getLoyaltyCode());
        }

        assertThat(columnExists(rawConnection, table, "name")).isFalse();
        assertThat(columnExists(rawConnection, table, "full_name")).isTrue();
        assertThat(columnIsNotNull(rawConnection, table, "loyalty_code")).isTrue();

        Map<String, Boolean> baselineById = readHistoryBaselineFlags(rawConnection);
        assertThat(baselineById).containsKeys("v1", "v2", "v3");
        assertThat(baselineById.values()).as("a real, non-empty-database migration is never baselined")
                .containsOnly(false);
    }

    /**
     * Scenario: once {@code v2} has genuinely applied (checksum recorded), corrupting its recorded
     * checksum in the history table (standing in for the released file having changed, or the record
     * itself having been corrupted) refuses the very next {@code open(...)} outright, naming {@code v2}
     * — and touches no further data: the row values written by the first, successful open survive
     * unchanged.
     */
    // Pins DATABASE-E2E-EVOLUTION-5
    @Test
    void aTamperedReleaseChecksumRefusesTheNextOpenWithNoFurtherDataTouched(
            @NotNull Connection rawConnection) throws SQLException {
        String table = SeEvoDatabaseConfigs.customerPhysicalTableName();
        seedV1Shape(rawConnection, table, "Carol");

        try (KekropDatabase ignored = KekropDatabase.open(SeEvoDatabaseConfigs.strict())) {
            // First open: the real migration runs and succeeds (proven by the sibling test above).
        }

        try (PreparedStatement statement = rawConnection.prepareStatement(
                "UPDATE " + SeEvoDatabaseConfigs.historyPhysicalTableName() + " SET checksum = ? WHERE id = ?")) {
            statement.setString(1, "0000000000000000000000000000000000000000000000000000000000000000");
            statement.setString(2, "v2");
            int updated = statement.executeUpdate();
            assertThat(updated).as("the 'v2' history row must exist after the first open").isEqualTo(1);
        }

        String fullNameBefore = readSingleFullName(rawConnection, table);

        assertThatThrownBy(() -> KekropDatabase.open(SeEvoDatabaseConfigs.strict()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("v2")
                .hasMessageContaining("checksum");

        assertThat(readSingleFullName(rawConnection, table)).isEqualTo(fullNameBefore);
    }

    private static void seedV1Shape(@NotNull Connection connection, @NotNull String table,
                                     @NotNull String... names) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE " + table + " (id bigint GENERATED ALWAYS AS IDENTITY "
                    + "PRIMARY KEY, name varchar(255) NOT NULL, version bigint)");
        }
        try (PreparedStatement statement =
                     connection.prepareStatement("INSERT INTO " + table + " (name) VALUES (?)")) {
            for (String name : names) {
                statement.setString(1, name);
                statement.executeUpdate();
            }
        }
    }

    private static @NotNull String readSingleFullName(@NotNull Connection connection, @NotNull String table)
            throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT full_name FROM " + table + " ORDER BY id LIMIT 1")) {
            assertThat(rs.next()).isTrue();
            return rs.getString("full_name");
        }
    }

    private static @NotNull Map<String, Boolean> readHistoryBaselineFlags(@NotNull Connection connection)
            throws SQLException {
        Map<String, Boolean> result = new HashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT id, baseline FROM " + SeEvoDatabaseConfigs.historyPhysicalTableName())) {
            while (rs.next()) {
                result.put(rs.getString("id"), rs.getBoolean("baseline"));
            }
        }
        return result;
    }

    private static boolean columnExists(@NotNull Connection connection, @NotNull String tableName,
                                         @NotNull String columnName) throws SQLException {
        String sql = "SELECT EXISTS (SELECT 1 FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            statement.setString(2, columnName);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getBoolean(1);
            }
        }
    }

    private static boolean columnIsNotNull(@NotNull Connection connection, @NotNull String tableName,
                                            @NotNull String columnName) throws SQLException {
        String sql = "SELECT is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            statement.setString(2, columnName);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).as("column '" + columnName + "' must exist on " + tableName).isTrue();
                return "NO".equals(resultSet.getString("is_nullable"));
            }
        }
    }
}
