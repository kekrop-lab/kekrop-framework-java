package org.kekrop.it.sample;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropCondition;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.raw.KekropRow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * e2e oracle, scope points 1-5 and 7 — everything except the reconciliation
 * no-op assertion, which is {@link EnumColumnReconciliationIT}'s own, since it is the one this whole
 * Issue exists for and earns a dedicated suite. Driven against a real {@link MembershipEntity}, woven by
 * the real {@code kekrop-database-handler} codegen, against a real PostgreSQL.
 */
@ExtendWith(SchemaResetExtension.class)
class EnumAttributeIT {

    @Test
    void savingWritesTheConstantsNameIntoTheColumnVerifiedThroughTheRawLane() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            MembershipEntity member = new MembershipEntity("Aria", MembershipTier.GOLD);
            member.save();

            // Verified through the RAW lane, reading the column as a plain String - never only through
            // the typed accessor, which would prove nothing about what is actually stored.
            String physicalTableName = SampleDatabaseConfigs.membershipEntityPhysicalTableName();
            List<KekropRow> rows = db.query(
                    "SELECT tier FROM " + physicalTableName + " WHERE id = ?", member.id());

            assertThat(rows).hasSize(1);
            assertThat(rows.get(0).getString("tier")).isEqualTo("GOLD");
        }
    }

    @Test
    void readingMaterializesTheEnumConstantBackFromAValidColumn() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<MembershipEntity> table = db.table(MembershipEntity.class);
            MembershipEntity member = new MembershipEntity("Aria", MembershipTier.SILVER);
            member.save();

            MembershipEntity reloaded = table.get(member.id()).orElseThrow();

            assertThat(reloaded.getTier()).isEqualTo(MembershipTier.SILVER);
        }
    }

    @Test
    void aNullColumnMaterializesToNullNeverToAThrownException() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<MembershipEntity> table = db.table(MembershipEntity.class);
            MembershipEntity member = new MembershipEntity("Aria", null);
            member.save();

            MembershipEntity reloaded = table.get(member.id()).orElseThrow();

            assertThat(reloaded.getTier()).isNull();
        }
    }

    @Test
    void conditionFilteringAcceptsTheEnumValueDirectlyForEqWithNoNameCallAtTheCallSite() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<MembershipEntity> table = db.table(MembershipEntity.class);
            new MembershipEntity("Aria", MembershipTier.GOLD).save();
            new MembershipEntity("Boro", MembershipTier.SILVER).save();

            List<MembershipEntity> found = table.where(KekropCondition.field("tier").eq(MembershipTier.GOLD))
                    .fetch();

            assertThat(found).extracting(MembershipEntity::getHolder).containsExactly("Aria");
        }
    }

    @Test
    void conditionFilteringAcceptsTheEnumValueDirectlyForInWithNoNameCallAtTheCallSite() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<MembershipEntity> table = db.table(MembershipEntity.class);
            new MembershipEntity("Aria", MembershipTier.GOLD).save();
            new MembershipEntity("Boro", MembershipTier.SILVER).save();
            new MembershipEntity("Cato", MembershipTier.BRONZE).save();

            List<MembershipEntity> found = table.where(
                    KekropCondition.field("tier").in(MembershipTier.SILVER, MembershipTier.BRONZE)).fetch();

            assertThat(found).extracting(MembershipEntity::getHolder).containsExactlyInAnyOrder("Boro", "Cato");
        }
    }

    @Test
    void aRowWithAnUnknownStoredValueFailsFastOnReadNamingTheValueAndKnownConstants() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<MembershipEntity> table = db.table(MembershipEntity.class);
            MembershipEntity member = new MembershipEntity("Aria", MembershipTier.GOLD);
            member.save();

            // The bad value is written through the RAW lane first - never through the typed accessor,
            // which the type system would refuse.
            String physicalTableName = SampleDatabaseConfigs.membershipEntityPhysicalTableName();
            db.execute("UPDATE " + physicalTableName + " SET tier = ? WHERE id = ?", "PLATINUM", member.id());

            assertThatThrownBy(() -> table.get(member.id()))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("tier")
                    .hasMessageContaining("PLATINUM")
                    .hasMessageContaining(MembershipTier.class.getName())
                    .hasMessageContaining(Arrays.toString(MembershipTier.values()));
        }
    }

    @Test
    void theStartupScanAbortsOpenOnABadStoredValueThenSucceedsOnceTheValueIsCleaned(
            @NotNull Connection rawConnection) throws SQLException {
        String physicalTableName = SampleDatabaseConfigs.membershipEntityPhysicalTableName();
        long id;
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            MembershipEntity member = new MembershipEntity("Aria", MembershipTier.GOLD);
            member.save();
            id = member.id();
        }

        // Corrupt the stored value through the raw lane, on an independent connection, with no
        // KekropDatabase open at all.
        updateTierColumn(rawConnection, physicalTableName, "PLATINUM", id);

        // Given: a fresh open must run the startup validation scan before it ever
        // returns - the open itself fails, addressed with the table, the column, the offending value and
        // the known constants.
        assertThatThrownBy(() -> KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(physicalTableName)
                .hasMessageContaining("tier")
                .hasMessageContaining("PLATINUM")
                .hasMessageContaining(Arrays.toString(MembershipTier.values()));

        // When: the offending value is cleaned back to a known constant.
        updateTierColumn(rawConnection, physicalTableName, "GOLD", id);

        // Then: the open now succeeds.
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            MembershipEntity reloaded = db.table(MembershipEntity.class).get(id).orElseThrow();
            assertThat(reloaded.getTier()).isEqualTo(MembershipTier.GOLD);
        }
    }

    @Test
    void thePhysicalColumnIsAPlainVarcharColumnNeverANativeEnumTypeOrACheckConstraint(
            @NotNull Connection rawConnection) throws SQLException {
        String physicalTableName = SampleDatabaseConfigs.membershipEntityPhysicalTableName();

        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            assertThat(db).isNotNull();
        }

        String sql = "SELECT data_type, character_maximum_length FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = ? AND column_name = 'tier'";
        try (PreparedStatement statement = rawConnection.prepareStatement(sql)) {
            statement.setString(1, physicalTableName);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).as("'tier' column must exist on '%s'", physicalTableName).isTrue();
                assertThat(resultSet.getString("data_type")).isEqualTo("character varying");
                assertThat(resultSet.getInt("character_maximum_length")).isEqualTo(10);
            }
        }

        assertThat(checkConstraintCount(rawConnection, physicalTableName)).isZero();
    }

    private static void updateTierColumn(@NotNull Connection connection, @NotNull String physicalTableName,
                                          @NotNull String value, long id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE " + physicalTableName + " SET tier = ? WHERE id = ?")) {
            statement.setString(1, value);
            statement.setLong(2, id);
            statement.executeUpdate();
        }
    }

    private static int checkConstraintCount(@NotNull Connection connection, @NotNull String physicalTableName)
            throws SQLException {
        // Scoped to the 'tier' column specifically (via constraint_column_usage), never a bare
        // per-table count: PostgreSQL 18 catalogs a column's own NOT NULL constraint (e.g. on 'holder'
        // or the id primary key) as a check_constraints row too, which would produce a false positive
        // here - "tier" itself declares no notNull and no CHECK, so this must read exactly zero.
        String sql = "SELECT count(*) FROM information_schema.check_constraints cc "
                + "JOIN information_schema.constraint_column_usage ccu "
                + "ON cc.constraint_name = ccu.constraint_name AND cc.constraint_schema = ccu.constraint_schema "
                + "WHERE ccu.table_schema = 'public' AND ccu.table_name = ? AND ccu.column_name = 'tier'";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, physicalTableName);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getInt(1);
            }
        }
    }
}
