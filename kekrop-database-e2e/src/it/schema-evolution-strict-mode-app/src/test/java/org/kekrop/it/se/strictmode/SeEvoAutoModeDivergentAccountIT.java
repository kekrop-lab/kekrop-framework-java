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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * QA gap-probe: what {@code AUTO} mode actually does against the SAME
 * divergent-database premise {@code SeEvoDivergentAccountIT} already proves {@code STRICT} refuses —
 * reusing the identical fixture ({@link SeEvoDivergentAccount}, its own {@code email} user {@code NOT
 * NULL} column with no covering entry and no seed), opened via {@link SeEvoDatabaseConfigs#auto}
 * instead of {@code #strict}. {@code kekrop-database/README.md} § "strict and auto mode" describes
 * {@code auto} in one unqualified sentence — "a destructive change simply runs" — with no caveat for
 * this exact category. See {@code SeEvoAutoModeDivergentAccountIT}'s own finding, if any, in the MR.
 */
@ExtendWith(SchemaResetExtension.class)
class SeEvoAutoModeDivergentAccountIT {

    // Pins DATABASE-E2E-EVOLUTION-10
    @Test
    void autoModeOnTheSameDivergentPremiseDoesNotSilentlySucceed(@NotNull Connection rawConnection)
            throws SQLException {
        String table = SeEvoDatabaseConfigs.divergentAccountPhysicalTableName();
        try (Statement statement = rawConnection.createStatement()) {
            statement.execute("CREATE TABLE " + table
                    + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, version bigint)");
            statement.execute("INSERT INTO " + table + " DEFAULT VALUES");
        }

        // README ("strict and auto mode"): "auto — ... a destructive change simply runs." Unlike
        // STRICT's own addressed, nothing-executed refusal (SeEvoDivergentAccountIT), AUTO never
        // consults enforceStrictMode at all — the plan is executed as-is. But this specific destructive
        // shape (a user NOT NULL column added to an already-populated table, with no seed anywhere: no
        // change-log entry, hence no `fill`) has no value to backfill the pre-existing row with, in
        // EITHER mode — the framework only ever seeds such an addition via a change-log entry's own
        // `fill`, which AUTO does not invent on its own. The rendered `ALTER TABLE ... ADD COLUMN
        // email ... NOT NULL` (PostgresDialect, no DEFAULT clause) is therefore still rejected, by
        // PostgreSQL itself this time — not by the framework's own addressed check — since AUTO skips
        // straight to execute() with no pre-flight validation of its own.
        assertThatThrownBy(() -> KekropDatabase.open(SeEvoDatabaseConfigs.auto("se_evo_divergent_account")))
                .as("PostgreSQL itself rejects the ADD COLUMN ... NOT NULL on a populated table")
                .hasRootCauseInstanceOf(SQLException.class);

        assertThat(columnExists(rawConnection, table, "email"))
                .as("PostgreSQL itself rejects the statement — the column never actually lands").isFalse();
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
