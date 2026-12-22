package org.kekrop.it.cross.entity;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Set;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The standing end-to-end oracle for the built-in row-timestamp flags' CROSS-MODULE case
 * against a real PostgreSQL — the counterpart of {@code sample-app}'s own {@code
 * BuiltInRowTimestampsIT} (same-module) and {@code CrossModuleDonorEntityIT} (cross-module but no timestamp flags): {@link Vault} extends {@code AuditedRelic}, a donor compiled
 * and woven in a THIRD, sibling reactor module ({@code audit-donor-module}) that declares {@code
 * @TableSuperclass(createdAt = true, updatedAt = true)} with no {@code @Table} of its own; {@link
 * Beacon} extends {@code Creature} (donor-module's EXISTING chain, both flags at their {@code
 * @TableSuperclass} default {@code false}) and turns {@code updatedAt} on itself via its own {@code
 * @Table(updatedAt = true)}. Together the two prove BOTH monotone-OR shapes — "donor-on, subclass-silent
 * stays on" ({@link Vault}) and "donor-off, subclass-on turns on" ({@link Beacon}) — resolved through the
 * compile-classpath-jar neighbor-resolution fallback rather than merely within one compilation unit.
 *
 * <p>Every column asserted is read back through an INDEPENDENT raw JDBC connection, never merely from
 * the in-memory instance, exactly like {@code CrossModuleDonorEntityIT} and {@code
 * BuiltInRowTimestampsIT} both already do.
 */
@ExtendWith(CrossModuleSchemaResetExtension.class)
class CrossModuleRowTimestampsIT {

    // --- Vault: donor-on ("AuditedRelic", a THIRD sibling module), subclass-silent -> stays on ---------

    /**
     * A fresh {@code save()} stamps both columns with ONE identical instant, and both survive a
     * read-back from the database UNCHANGED — the framework writes them, {@link Vault} declares neither
     * a Java field nor an {@code @Attribute} for either column, so nothing in application code CAN write
     * them.
     */
    // Pins DATABASE-E2E-CROSS-12
    @Test
    void vaultInsertStampsBothDonorContributedColumnsWithOneEqualInstantThatRoundTripsUnchanged(
            @NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(CrossModuleDatabaseConfigs.fromEnvironment())) {
            Vault vault = new Vault("gold reserve");

            vault.save();
            Long id = vault.id();
            assertThat(id).isNotNull();

            Instant createdAt = vault.createdAt();
            Instant updatedAt = vault.updatedAt();
            assertThat(createdAt).isNotNull();
            assertThat(updatedAt).isNotNull();
            assertThat(createdAt).isEqualTo(updatedAt);

            String physicalTable = CrossModuleDatabaseConfigs.vaultPhysicalTableName();
            assertThat(readInstantColumn(rawConnection, physicalTable, id, "created_at")).isEqualTo(createdAt);
            assertThat(readInstantColumn(rawConnection, physicalTable, id, "updated_at")).isEqualTo(updatedAt);
        }
    }

    /**
     * A second {@code save()} (the UPDATE branch) leaves {@code createdAt} untouched and advances
     * {@code updatedAt} strictly forward — {@code created_at} never moves after INSERT, {@code
     * updated_at} moves on every UPDATE.
     */
    // Pins DATABASE-E2E-CROSS-13
    @Test
    void vaultSecondSaveLeavesCreatedAtUnchangedAndAdvancesUpdatedAt() {
        try (KekropDatabase ignored = KekropDatabase.open(CrossModuleDatabaseConfigs.fromEnvironment())) {
            Vault vault = new Vault("gold reserve");
            vault.save();
            Instant firstCreatedAt = vault.createdAt();
            Instant firstUpdatedAt = vault.updatedAt();

            vault.setName("silver reserve");
            vault.save();

            assertThat(vault.createdAt()).isEqualTo(firstCreatedAt);
            assertThat(vault.updatedAt()).isAfter(firstUpdatedAt);
        }
    }

    /**
     * {@link Vault}'s own {@code @BeforeUpdate} hook computes {@code changedAttributes(old, this)}
     * BEFORE the framework stamps either donor-contributed column, so its result never carries {@code
     * created_at}/{@code updated_at} — only what the caller itself changed.
     */
    // Pins DATABASE-E2E-CROSS-14
    @Test
    void vaultChangedAttributesNeverReportsTheDonorContributedTimestampColumns() {
        try (KekropDatabase ignored = KekropDatabase.open(CrossModuleDatabaseConfigs.fromEnvironment())) {
            Vault vault = new Vault("gold reserve");
            vault.save();

            vault.setName("bronze reserve");
            vault.save();

            Set<String> changed = vault.lastChangedAttributes();
            assertThat(changed).isEqualTo(Set.of("name"));
            assertThat(changed).doesNotContain("created_at", "updated_at");

            // A second update with no field mutated in between: still no timestamp leakage.
            vault.save();
            assertThat(vault.lastChangedAttributes()).isEmpty();
        }
    }

    /**
     * The reconciled schema carries both donor-contributed columns as {@code NOT NULL} — the "donor-on,
     * subclass-silent stays on" monotone-OR shape, for BOTH flags at once, resolved purely from {@code
     * AuditedRelic}'s jar (no {@code @Table(createdAt = ...)}/{@code @Table(updatedAt = ...)} appears
     * anywhere on {@link Vault} itself).
     */
    // Pins DATABASE-E2E-CROSS-15
    @Test
    void vaultReconciledSchemaCarriesBothDonorContributedColumnsAsNotNull(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(CrossModuleDatabaseConfigs.fromEnvironment())) {
            String physicalTable = CrossModuleDatabaseConfigs.vaultPhysicalTableName();

            assertThat(columnIsNotNull(rawConnection, physicalTable, "created_at")).isTrue();
            assertThat(columnIsNotNull(rawConnection, physicalTable, "updated_at")).isTrue();
            assertThat(columnDataType(rawConnection, physicalTable, "created_at"))
                    .as("the right type for an Instant column").isEqualTo("timestamp with time zone");
            assertThat(columnDataType(rawConnection, physicalTable, "updated_at"))
                    .as("the right type for an Instant column").isEqualTo("timestamp with time zone");
        }
    }

    // --- Beacon: donor-off ("Creature", donor-module's EXISTING chain), subclass-on -> turns on --------

    /**
     * {@link Beacon} never declares {@code createdAt}, and neither does anything in its donor chain
     * ({@code Creature}/{@code Base}, both at the {@code @TableSuperclass} default {@code false}): no
     * {@code created_at} column exists, and calling {@code createdAt()} throws the addressed
     * "flag not enabled" exception naming the class and the flag, rather than returning {@code null} —
     * the "donor-off, subclass-silent stays off" control case, proving the OR does not spuriously turn
     * a flag on across the boundary.
     */
    // Pins DATABASE-E2E-CROSS-16
    @Test
    void beaconHasNoCreatedAtColumnAndThrowsOnCreatedAt(@NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(CrossModuleDatabaseConfigs.fromEnvironment())) {
            String physicalTable = CrossModuleDatabaseConfigs.beaconPhysicalTableName();

            assertThat(columnExists(rawConnection, physicalTable, "created_at")).isFalse();

            Beacon beacon = new Beacon("north tower");

            assertThatThrownBy(beacon::createdAt)
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("Beacon")
                    .hasMessageContaining("createdAt = true");
        }
    }

    /**
     * {@link Beacon}'s own {@code @Table(updatedAt = true)} turns the column ON despite its donor chain
     * ({@code Creature}/{@code Base}) leaving it OFF — the "donor-off, subclass-on turns on" monotone-OR
     * shape, exercised across the SAME module boundary already established. Stamped at INSERT and
     * advanced on every UPDATE, exactly like {@link Vault}'s own donor-contributed column.
     */
    // Pins DATABASE-E2E-CROSS-17
    @Test
    void beaconTurnsOnUpdatedAtItselfAndAdvancesItOnEveryUpdate(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(CrossModuleDatabaseConfigs.fromEnvironment())) {
            String physicalTable = CrossModuleDatabaseConfigs.beaconPhysicalTableName();
            assertThat(columnIsNotNull(rawConnection, physicalTable, "updated_at")).isTrue();

            Beacon beacon = new Beacon("north tower");
            beacon.save();
            Long id = beacon.id();
            assertThat(id).isNotNull();

            Instant firstUpdatedAt = beacon.updatedAt();
            assertThat(firstUpdatedAt).isNotNull();
            assertThat(readInstantColumn(rawConnection, physicalTable, id, "updated_at")).isEqualTo(firstUpdatedAt);

            beacon.setLocation("south tower");
            beacon.save();

            assertThat(beacon.updatedAt()).isAfter(firstUpdatedAt);
            assertThat(readInstantColumn(rawConnection, physicalTable, id, "updated_at"))
                    .isEqualTo(beacon.updatedAt());
        }
    }

    // --- Raw JDBC verification helpers -------------------------------------------------------------------

    private static @Nullable Instant readInstantColumn(@NotNull Connection connection, @NotNull String table,
                                                         @NotNull Long id, @NotNull String column)
            throws SQLException {
        try (PreparedStatement statement =
                     connection.prepareStatement("SELECT " + column + " FROM " + table + " WHERE id = ?")) {
            statement.setLong(1, id);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).isTrue();
                Timestamp timestamp = resultSet.getTimestamp(column);
                return timestamp == null ? null : timestamp.toInstant();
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

    private static @NotNull String columnDataType(@NotNull Connection connection, @NotNull String tableName,
                                                   @NotNull String columnName) throws SQLException {
        String sql = "SELECT data_type FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            statement.setString(2, columnName);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).as("column '" + columnName + "' must exist on " + tableName).isTrue();
                return resultSet.getString("data_type");
            }
        }
    }

    private static boolean columnIsNotNull(@NotNull Connection connection, @NotNull String tableName,
                                            @NotNull String columnName) throws SQLException {
        String sql = "SELECT is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            statement.setString(2, columnName);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).as("column '" + columnName + "' must exist on " + tableName).isTrue();
                return "NO".equals(resultSet.getString("is_nullable"));
            }
        }
    }
}
