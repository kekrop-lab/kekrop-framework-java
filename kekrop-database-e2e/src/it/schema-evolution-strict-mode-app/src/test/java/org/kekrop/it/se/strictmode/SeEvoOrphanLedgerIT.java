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
 * QA gap-probe: the standing end-to-end oracle for a {@code drop-table}
 * change-log entry, through the real declarative YAML + build + {@code KekropDatabase.open(...)} path —
 * the fourth README-documented declarative shape ({@code kekrop-database/README.md} § "Writing an
 * entry") this rig had not yet exercised. Unlike {@code rename-table}/{@code drop-column} above, a
 * dropped table maps to no entity at all going forward — the pre-existing physical table
 * ({@code kekrop_se_evo_orphan_ledger}, seeded by raw SQL, already holding a row) is an orphan under the
 * framework's own table-name prefix with no registered counterpart; without the covering entry it would
 * be exactly {@code SeEvoDivergentAccountIT}'s own refusal shape (an orphan-table drop is the identical
 * {@code SchemaOperation.DropTable} kind {@code enforceStrictMode} flags), but the change log applies
 * the drop for real BEFORE the reconciler ever sees it as an orphan (the "covered by an entry" ordering
 * {@code SchemaReconciler}'s own class Javadoc documents), so {@code open(...)} succeeds and the table is
 * genuinely gone.
 */
@ExtendWith(SchemaResetExtension.class)
class SeEvoOrphanLedgerIT {

    // Pins DATABASE-E2E-EVOLUTION-12
    @Test
    void dropTableEntryRemovesTheOrphanTableForReal(@NotNull Connection rawConnection) throws SQLException {
        String table = SeEvoDatabaseConfigs.orphanLedgerPhysicalTableName();
        try (Statement statement = rawConnection.createStatement()) {
            statement.execute("CREATE TABLE " + table
                    + " (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, note varchar(50))");
            statement.execute("INSERT INTO " + table + " (note) VALUES ('legacy row')");
        }

        try (KekropDatabase ignored = KekropDatabase.open(SeEvoDatabaseConfigs.strict("se_evo_orphan_ledger"))) {
            // Reconciliation ran on open(); nothing further to do here.
        }

        assertThat(tableExists(rawConnection, table))
                .as("the dropped orphan table must no longer exist").isFalse();
    }

    private static boolean tableExists(@NotNull Connection connection, @NotNull String tableName) throws SQLException {
        String sql = "SELECT EXISTS (SELECT 1 FROM information_schema.tables "
                + "WHERE table_schema = 'public' AND table_name = ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getBoolean(1);
            }
        }
    }
}
