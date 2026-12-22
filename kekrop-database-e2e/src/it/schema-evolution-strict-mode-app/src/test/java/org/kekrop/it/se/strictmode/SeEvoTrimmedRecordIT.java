package org.kekrop.it.se.strictmode;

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
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * QA gap-probe: the standing end-to-end oracle for a {@code drop-column}
 * change-log entry, through the real declarative YAML + build + {@code KekropDatabase.open(...)} path —
 * the README documents this shape ({@code kekrop-database/README.md} § "Writing an entry") alongside
 * {@code rename-column}/{@code rename-table}/{@code drop-table}, but before this Task's round 2 only
 * {@code rename-column}/{@code change-type}/{@code add-column} had an end-to-end proof in this rig.
 * {@link SeEvoTrimmedRecord} no longer declares the pre-existing {@code legacy} column; the covering
 * entry must drop it for real while every surviving row/column is preserved.
 */
@ExtendWith(SchemaResetExtension.class)
class SeEvoTrimmedRecordIT {

    // Pins DATABASE-E2E-EVOLUTION-13
    @Test
    void dropColumnEntryPreservesSurvivingRowsAndColumns(@NotNull Connection rawConnection) throws SQLException {
        String table = SeEvoDatabaseConfigs.trimmedRecordPhysicalTableName();
        try (Statement statement = rawConnection.createStatement()) {
            statement.execute("CREATE TABLE " + table + " (id bigint GENERATED ALWAYS AS IDENTITY "
                    + "PRIMARY KEY, keep varchar(100) NOT NULL, legacy varchar(50), version bigint)");
            statement.execute("INSERT INTO " + table + " (keep, legacy) VALUES "
                    + "('alpha', 'drop-me'), ('bravo', 'drop-me-too')");
        }

        try (KekropDatabase ignored = KekropDatabase.open(SeEvoDatabaseConfigs.strict("se_evo_trimmed_record"))) {
            // Reconciliation ran on open(); nothing further to do here.
        }

        assertThat(columnExists(rawConnection, table, "legacy"))
                .as("the dropped column must no longer exist").isFalse();
        assertThat(keepValues(rawConnection, table))
                .as("every surviving row's own 'keep' column must be preserved")
                .containsExactlyInAnyOrder("alpha", "bravo");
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

    private static @NotNull List<@NotNull String> keepValues(@NotNull Connection connection,
                                                               @NotNull String tableName) throws SQLException {
        List<String> values = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT keep FROM " + tableName)) {
            while (resultSet.next()) {
                values.add(resultSet.getString("keep"));
            }
        }
        return values;
    }
}
