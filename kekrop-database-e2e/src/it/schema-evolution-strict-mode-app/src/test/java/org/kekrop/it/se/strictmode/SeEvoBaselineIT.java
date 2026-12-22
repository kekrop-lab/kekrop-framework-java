package org.kekrop.it.se.strictmode;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The standing end-to-end oracle for "fresh database -&gt; baseline"
 * against a real PostgreSQL: {@link SeEvoBaselineWidget}'s own pending {@code current.yaml} entry names a
 * column that never existed on this entity's model at all. If baseline genuinely ran that entry as real
 * SQL against the freshly-created table, {@code open(...)} would fail with an "unknown column" error;
 * instead it only RECORDS the entry as already applied, so {@code open(...)} succeeds.
 */
@ExtendWith(SchemaResetExtension.class)
class SeEvoBaselineIT {

    // Pins DATABASE-E2E-EVOLUTION-7
    @Test
    void freshDatabaseIsBaselinedAndThePendingEntryIsRecordedButNeverExecuted(
            @NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(SeEvoDatabaseConfigs.strict("se_evo_baseline_widget"))) {
            // Reconciliation ran on open(); nothing further to do here.
        }

        String table = SeEvoDatabaseConfigs.baselineWidgetPhysicalTableName();
        assertThat(columnExists(rawConnection, table, "name")).isTrue();
        assertThat(columnExists(rawConnection, table, "legacy_name"))
                .as("baseline never executes a pending entry's SQL").isFalse();

        try (Statement statement = rawConnection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT baseline FROM "
                     + SeEvoDatabaseConfigs.historyPhysicalTableName() + " WHERE id = 'rename-legacy-name'")) {
            assertThat(rs.next()).as("the pending entry must be recorded, even though never executed").isTrue();
            assertThat(rs.getBoolean("baseline")).isTrue();
        }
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
}
