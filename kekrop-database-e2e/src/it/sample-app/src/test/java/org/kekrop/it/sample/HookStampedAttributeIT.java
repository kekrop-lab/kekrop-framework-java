package org.kekrop.it.sample;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * QA e2e oracle ("hooks plus attributes together", real database): {@link
 * StampingDonor}'s own {@code @BeforeInsert} hook stamps its own {@code @Attribute}-declared field, and
 * the stamped value must reach {@link StampedGadgetEntity}'s own persisted row — not merely the in-memory
 * instance the hook mutated directly.
 */
@ExtendWith(SchemaResetExtension.class)
class HookStampedAttributeIT {

    @Test
    void donorHookStampedAttributeReachesThePersistedRowOnInsert(@NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<StampedGadgetEntity> table = db.table(StampedGadgetEntity.class);

            StampedGadgetEntity gadget = new StampedGadgetEntity("SKU-STAMP-1");
            // Never set by test code — the donor's own @BeforeInsert hook is the ONLY writer.
            assertThat(gadget.getStampedBy()).isNull();

            gadget.save();
            Long id = gadget.id();
            assertThat(id).isNotNull();
            assertThat(gadget.getStampedBy())
                    .as("the donor's own hook mutated its own field on the in-memory instance")
                    .isEqualTo("donor-hook");

            // Read back through the framework itself.
            StampedGadgetEntity reloaded = table.get(id).orElseThrow();
            assertThat(reloaded.getSku()).isEqualTo("SKU-STAMP-1");
            assertThat(reloaded.getStampedBy())
                    .as("the hook-stamped value round-trips through the framework's own read path")
                    .isEqualTo("donor-hook");

            // Read back through an INDEPENDENT raw connection: the stamped value genuinely landed in
            // the persisted row, not merely in the in-memory instance the hook mutated directly.
            String physicalTable = SampleDatabaseConfigs.stampedGadgetEntityPhysicalTableName();
            assertThat(readString(rawConnection, physicalTable, id, "stamped_by")).isEqualTo("donor-hook");
            assertThat(readString(rawConnection, physicalTable, id, "sku")).isEqualTo("SKU-STAMP-1");
        }
    }

    private static @Nullable String readString(@NotNull Connection connection, @NotNull String table,
                                                 @NotNull Long id, @NotNull String column) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "SELECT " + column + " FROM " + table + " WHERE id = ?");
        statement.setLong(1, id);
        try (ResultSet resultSet = statement.executeQuery()) {
            assertThat(resultSet.next()).isTrue();
            return resultSet.getString(column);
        }
    }
}
