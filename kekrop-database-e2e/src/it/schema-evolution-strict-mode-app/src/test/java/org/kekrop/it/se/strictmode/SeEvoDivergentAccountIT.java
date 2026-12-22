package org.kekrop.it.se.strictmode;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The standing end-to-end oracle for "a divergent database refused with no data touched"
 * against a real PostgreSQL: {@link SeEvoDivergentAccount} declares a user {@code
 * NOT NULL} column ({@code email}) with no covering change-log entry; the pre-existing table already
 * holds a row and has no such column at all — adding it is destructive in {@code STRICT} mode, and the
 * WHOLE plan refuses before any DDL runs.
 */
@ExtendWith(SchemaResetExtension.class)
class SeEvoDivergentAccountIT {

    // Pins DATABASE-E2E-EVOLUTION-8
    @Test
    void aDivergentPopulatedTableRefusesTheWholeOpenWithNoDdlEverExecuted(
            @NotNull Connection rawConnection) throws SQLException {
        String table = SeEvoDatabaseConfigs.divergentAccountPhysicalTableName();
        try (Statement statement = rawConnection.createStatement()) {
            statement.execute("CREATE TABLE " + table
                    + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, version bigint)");
            statement.execute("INSERT INTO " + table + " DEFAULT VALUES");
        }

        assertThatThrownBy(() -> KekropDatabase.open(SeEvoDatabaseConfigs.strict("se_evo_divergent_account")))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(table)
                .hasMessageContaining("email");

        assertThat(columnExists(rawConnection, table, "email"))
                .as("nothing was executed — the column must still be absent").isFalse();
        assertThat(rowCount(rawConnection, table)).isEqualTo(1);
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

    private static long rowCount(@NotNull Connection connection, @NotNull String tableName) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + tableName)) {
            assertThat(rs.next()).isTrue();
            return rs.getLong(1);
        }
    }
}
