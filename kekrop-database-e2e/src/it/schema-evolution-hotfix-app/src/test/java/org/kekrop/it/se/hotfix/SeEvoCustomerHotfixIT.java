package org.kekrop.it.se.hotfix;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The standing end-to-end oracle for the hotfix line of the schema-evolution change log
 * against a real PostgreSQL: this artifact's own baked change-log head is {@code v2h} (a
 * narrowing {@code change-type} on a shared ancestor's {@code v2}), a SIBLING of the {@code
 * schema-evolution-upgrade-app} sandbox's own {@code v3} — both descend from the byte-identical {@code
 * v1}/{@code v2}, but neither artifact's change-log tree ever names the other's own divergent release.
 */
@ExtendWith(SchemaResetExtension.class)
class SeEvoCustomerHotfixIT {

    private static final @NotNull String LONG_NAME = "A".repeat(60);

    /**
     * A database pre-populated with the shared {@code v1} shape is opened with this artifact, whose own
     * change-log head is {@code v2h}. The framework applies {@code v2} (rename) then {@code v2h}
     * (narrowing change-type, real data conversion via {@code using}), preserving every row (one of them
     * truncated to the new, narrower length by the entry's own conversion expression) — and never reaches
     * for the sibling sandbox's own {@code v3}: no {@code loyalty_code} column is ever created.
     */
    // Pins DATABASE-E2E-EVOLUTION-6
    @Test
    void hotfixLineAppliesItsOwnNarrowingChangeTypeAndNeverPullsTheSiblingReleaseIn(
            @NotNull Connection rawConnection) throws SQLException {
        String table = SeEvoDatabaseConfigs.customerPhysicalTableName();
        try (Statement statement = rawConnection.createStatement()) {
            statement.execute("CREATE TABLE " + table + " (id bigint GENERATED ALWAYS AS IDENTITY "
                    + "PRIMARY KEY, name varchar(255) NOT NULL, version bigint)");
        }
        long shortNameId;
        long longNameId;
        try (PreparedStatement statement =
                     rawConnection.prepareStatement("INSERT INTO " + table + " (name) VALUES (?) RETURNING id")) {
            statement.setString(1, "Dana");
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).isTrue();
                shortNameId = rs.getLong(1);
            }
            statement.setString(1, LONG_NAME);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).isTrue();
                longNameId = rs.getLong(1);
            }
        }

        try (KekropDatabase db = KekropDatabase.open(SeEvoDatabaseConfigs.strict())) {
            KekropTableController<SeEvoCustomer> controller = db.table(SeEvoCustomer.class);

            SeEvoCustomer shortOne = controller.get(shortNameId).orElseThrow();
            assertThat(shortOne.getFullName()).isEqualTo("Dana");

            SeEvoCustomer longOne = controller.get(longNameId).orElseThrow();
            assertThat(longOne.getFullName()).isEqualTo(LONG_NAME.substring(0, 50));
        }

        assertThat(columnLength(rawConnection, table, "full_name")).isEqualTo(50);
        assertThat(columnExists(rawConnection, table, "loyalty_code"))
                .as("the sibling sandbox's own mainline-only release must never apply here").isFalse();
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

    private static int columnLength(@NotNull Connection connection, @NotNull String tableName,
                                     @NotNull String columnName) throws SQLException {
        String sql = "SELECT character_maximum_length FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            statement.setString(2, columnName);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).as("column '" + columnName + "' must exist on " + tableName).isTrue();
                return resultSet.getInt("character_maximum_length");
            }
        }
    }
}
