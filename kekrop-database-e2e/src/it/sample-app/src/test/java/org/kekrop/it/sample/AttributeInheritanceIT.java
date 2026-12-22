package org.kekrop.it.sample;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * QA e2e oracle — attribute inheritance via {@code @TableSuperclass}, driven
 * against a REAL PostgreSQL (the priority-1 gap this suite exists to close: the feature had no
 * round-trip coverage beyond the handler module's own in-memory {@code kekropFromRow}/{@code
 * kekropAttributeValue} reflection tests).
 *
 * <p>Two independent chains share the same top donor ({@link AuditDonor}), proving it is woven exactly
 * once and correctly serves two unrelated entities with two entirely independent tables:
 * <ul>
 *     <li>{@link WidgetEntity} — a THREE-level chain ({@code WidgetEntity -> VersionedDonor ->
 *     AuditDonor});</li>
 *     <li>{@link GadgetEntity} — a TWO-level chain ({@code GadgetEntity -> AuditDonor}) directly.</li>
 * </ul>
 *
 * <p>Every column asserted is read back through an INDEPENDENT raw JDBC connection, never merely from
 * the in-memory instance — so a write-side regression that silently drops or misroutes a donor-declared
 * column is caught here.
 */
@ExtendWith(SchemaResetExtension.class)
class AttributeInheritanceIT {

    @Test
    void threeLevelChainRoundTripsEveryLevelsColumnInWidgetEntitysOwnTable(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<WidgetEntity> table = db.table(WidgetEntity.class);

            WidgetEntity widget = new WidgetEntity("Cog", new BigDecimal("9.99"));
            Instant createdAt = Instant.now();
            widget.setCreatedAt(createdAt);
            // revision (VersionedDonor's own attribute) deliberately left null on this row.
            widget.save();
            Long id = widget.id();
            assertThat(id).isNotNull();

            // Read back through the framework itself: all three levels' own fields hydrated in one call.
            WidgetEntity reloaded = table.get(id).orElseThrow();
            assertThat(reloaded.getName()).isEqualTo("Cog");
            assertThat(reloaded.getPrice()).isEqualByComparingTo("9.99");
            assertThat(reloaded.getCreatedAt()).isCloseTo(createdAt, within(1, ChronoUnit.MILLIS));
            assertThat(reloaded.getRevision()).as("VersionedDonor's own nullable attribute, never set on "
                    + "this row").isNull();
            assertThat(reloaded.getArchived()).as("VersionedDonor's own notNull attribute, defaulted").isFalse();
            assertThat(reloaded.getNote()).as("AuditDonor's own attribute this suite never touches at all")
                    .isNull();

            // Read back through an INDEPENDENT raw connection: every donor-declared column genuinely landed
            // in WidgetEntity's OWN table (kekrop_widget_entity) — not a separate donor table, no join.
            String physicalTable = SampleDatabaseConfigs.widgetEntityPhysicalTableName();
            assertThat(readString(rawConnection, physicalTable, id, "name")).isEqualTo("Cog");
            assertThat(readDecimal(rawConnection, physicalTable, id, "price")).isEqualByComparingTo("9.99");
            assertThat(readInstant(rawConnection, physicalTable, id, "created_at"))
                    .isCloseTo(createdAt, within(1, ChronoUnit.MILLIS));
            assertThat(readInt(rawConnection, physicalTable, id, "revision")).isNull();
            assertThat(readBoolean(rawConnection, physicalTable, id, "archived")).isFalse();
            assertThat(readString(rawConnection, physicalTable, id, "note")).isNull();

            // No table exists for either donor — "not an entity: no table of its own" (design).
            assertThat(tableExists(rawConnection, "kekrop_audit_donor")).isFalse();
            assertThat(tableExists(rawConnection, "kekrop_versioned_donor")).isFalse();
        }
    }

    @Test
    void threeLevelChainRoundTripsANonNullDonorOwnedNullableAttribute(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<WidgetEntity> table = db.table(WidgetEntity.class);

            WidgetEntity widget = new WidgetEntity("Sprocket", new BigDecimal("4.50"));
            widget.setCreatedAt(Instant.now());
            widget.setRevision(7);
            widget.setArchived(true);
            widget.save();
            Long id = widget.id();

            WidgetEntity reloaded = table.get(id).orElseThrow();
            assertThat(reloaded.getRevision()).isEqualTo(7);
            assertThat(reloaded.getArchived()).isTrue();

            String physicalTable = SampleDatabaseConfigs.widgetEntityPhysicalTableName();
            assertThat(readInt(rawConnection, physicalTable, id, "revision")).isEqualTo(7);
            assertThat(readBoolean(rawConnection, physicalTable, id, "archived")).isTrue();
        }
    }

    @Test
    void twoLevelChainSharesTheSameDonorAsTheThreeLevelChainWithNoCrossTalk(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<GadgetEntity> gadgetTable = db.table(GadgetEntity.class);
            KekropTableController<WidgetEntity> widgetTable = db.table(WidgetEntity.class);

            GadgetEntity gadget = new GadgetEntity("SKU-42");
            Instant createdAt = Instant.now();
            gadget.setCreatedAt(createdAt);
            gadget.setReleaseDate(LocalDate.of(2026, 8, 19));
            gadget.save();
            Long gadgetId = gadget.id();

            WidgetEntity widget = new WidgetEntity("Unrelated Widget", new BigDecimal("1.00"));
            widget.setCreatedAt(Instant.now());
            widget.save();

            // Both tables carry the SAME donor-declared logical shape (createdAt/note) independently.
            String gadgetPhysicalTable = SampleDatabaseConfigs.gadgetEntityPhysicalTableName();
            assertThat(readString(rawConnection, gadgetPhysicalTable, gadgetId, "sku")).isEqualTo("SKU-42");
            assertThat(readDate(rawConnection, gadgetPhysicalTable, gadgetId, "release_date"))
                    .isEqualTo(LocalDate.of(2026, 8, 19));
            assertThat(readInstant(rawConnection, gadgetPhysicalTable, gadgetId, "created_at"))
                    .isCloseTo(createdAt, within(1, ChronoUnit.MILLIS));
            assertThat(readString(rawConnection, gadgetPhysicalTable, gadgetId, "note"))
                    .as("AuditDonor's own attribute this suite never touches at all").isNull();

            // GadgetEntity's own table carries no trace of VersionedDonor's columns — that donor is not
            // in GadgetEntity's chain at all (it extends AuditDonor directly).
            assertThat(columnExists(rawConnection, gadgetPhysicalTable, "revision")).isFalse();
            assertThat(columnExists(rawConnection, gadgetPhysicalTable, "archived")).isFalse();

            // Both entities are independently readable, retrievable and counted through the framework.
            assertThat(gadgetTable.get(gadgetId)).isPresent();
            assertThat(gadgetTable.count()).isEqualTo(1L);
            assertThat(widgetTable.count()).isEqualTo(1L);
        }
    }

    // --- Raw JDBC verification helpers -------------------------------------------------------------------

    private static @Nullable String readString(@NotNull Connection connection, @NotNull String table,
                                                 @NotNull Long id, @NotNull String column) throws SQLException {
        try (ResultSet resultSet = selectColumn(connection, table, id, column)) {
            return resultSet.getString(column);
        }
    }

    private static @Nullable BigDecimal readDecimal(@NotNull Connection connection, @NotNull String table,
                                                      @NotNull Long id, @NotNull String column) throws SQLException {
        try (ResultSet resultSet = selectColumn(connection, table, id, column)) {
            return resultSet.getBigDecimal(column);
        }
    }

    private static @Nullable Integer readInt(@NotNull Connection connection, @NotNull String table,
                                              @NotNull Long id, @NotNull String column) throws SQLException {
        try (ResultSet resultSet = selectColumn(connection, table, id, column)) {
            int value = resultSet.getInt(column);
            return resultSet.wasNull() ? null : value;
        }
    }

    private static boolean readBoolean(@NotNull Connection connection, @NotNull String table,
                                        @NotNull Long id, @NotNull String column) throws SQLException {
        try (ResultSet resultSet = selectColumn(connection, table, id, column)) {
            return resultSet.getBoolean(column);
        }
    }

    private static @Nullable Instant readInstant(@NotNull Connection connection, @NotNull String table,
                                                  @NotNull Long id, @NotNull String column) throws SQLException {
        try (ResultSet resultSet = selectColumn(connection, table, id, column)) {
            Timestamp timestamp = resultSet.getTimestamp(column);
            return timestamp == null ? null : timestamp.toInstant();
        }
    }

    private static @Nullable LocalDate readDate(@NotNull Connection connection, @NotNull String table,
                                                 @NotNull Long id, @NotNull String column) throws SQLException {
        try (ResultSet resultSet = selectColumn(connection, table, id, column)) {
            java.sql.Date date = resultSet.getDate(column);
            return date == null ? null : date.toLocalDate();
        }
    }

    private static @NotNull ResultSet selectColumn(@NotNull Connection connection, @NotNull String table,
                                                     @NotNull Long id, @NotNull String column) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(
                "SELECT " + column + " FROM " + table + " WHERE id = ?");
        statement.setLong(1, id);
        ResultSet resultSet = statement.executeQuery();
        assertThat(resultSet.next()).isTrue();
        return resultSet;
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
