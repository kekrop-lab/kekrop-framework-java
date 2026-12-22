package org.kekrop.it.sample;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * — the one assertion the whole Issue exists for. {@code
 * SchemaReconciler} compares {@code actual.type != desired.type}; introspection has no way to know a
 * column was ever declared {@code ENUM} — it can only read back the physical {@code varchar} it finds as
 * {@code ColumnType.STRING}. A naive comparison would therefore answer "mismatch" on EVERY startup and
 * drop+recreate the {@code tier} column forever, never converging, with byte-identical DDL on both sides
 * of the drop - the DDL comparison alone could never catch this, since nothing about it looks wrong.
 *
 * <p>{@link SchemaReconciliationIT} only proves reconciliation works against a fresh, empty schema - a
 * test shaped that way would pass with the drop-forever defect fully present, since the very FIRST run
 * always creates the column from nothing regardless of which comparison the reconciler uses. This suite
 * exists to fail exactly where that shape cannot: the SECOND run, over an EXISTING enum column.
 *
 * <p>Proof, not inference: a real Postgres {@code ALTER TABLE ... DROP COLUMN} followed by {@code ADD
 * COLUMN} of the same name always appends the re-added column at the END of the table, moving its own
 * {@code ordinal_position} - and a {@code DROP COLUMN} discards that column's stored data for every row,
 * even though the table itself, and every other column, survives untouched. Both are checked directly
 * through an independent raw JDBC connection, never inferred from the absence of a thrown exception.
 */
@ExtendWith(SchemaResetExtension.class)
class EnumColumnReconciliationIT {

    @Test
    void secondReconciliationOverAnExistingEnumColumnPlansAndExecutesNothingAndARowWrittenBetweenTheTwoRunsSurvives(
            @NotNull Connection rawConnection) throws SQLException {
        String physicalTableName = SampleDatabaseConfigs.membershipEntityPhysicalTableName();

        // Given: the FIRST open reconciles the schema from nothing, creating the table and its
        // varchar-backed "tier" column - then a row is written between the two runs.
        long savedId;
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            MembershipEntity member = new MembershipEntity("Aria", MembershipTier.GOLD);
            member.save();
            savedId = member.id();
        }

        int ordinalBeforeSecondRun = ordinalPositionOf(rawConnection, physicalTableName, "tier");

        // When: a SECOND, independent open reconciles the SAME schema. The existing varchar column
        // introspects back as ColumnType.STRING, which a naive logical-type comparison against the
        // desired ColumnType.ENUM would read as a mismatch and drop+recreate.
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {

            // Then: the column was never touched - its ordinal_position is unchanged. A real drop+
            // recreate always appends the re-added column at the end of the table, which would have
            // moved it.
            int ordinalAfterSecondRun = ordinalPositionOf(rawConnection, physicalTableName, "tier");
            assertThat(ordinalAfterSecondRun).isEqualTo(ordinalBeforeSecondRun);

            // And: the row written between the two runs survived, WITH its enum value intact - a
            // DROP COLUMN would have discarded "tier"'s stored data for this row even if the table and
            // its other columns survived.
            MembershipEntity reloaded = db.table(MembershipEntity.class).get(savedId).orElseThrow();
            assertThat(reloaded.getHolder()).isEqualTo("Aria");
            assertThat(reloaded.getTier()).isEqualTo(MembershipTier.GOLD);
        }
    }

    private static int ordinalPositionOf(@NotNull Connection connection, @NotNull String table,
                                          @NotNull String column) throws SQLException {
        String sql = "SELECT ordinal_position FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            statement.setString(2, column);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).as("column '%s' must exist on '%s'", column, table).isTrue();
                return resultSet.getInt(1);
            }
        }
    }
}
