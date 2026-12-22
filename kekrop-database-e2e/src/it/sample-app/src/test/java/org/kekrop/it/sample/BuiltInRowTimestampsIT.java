package org.kekrop.it.sample;

import java.math.BigDecimal;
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
 * The standing end-to-end oracle for built-in row timestamps against a real
 * PostgreSQL — {@link StampedAuditedItem}, a sample {@code @Table} entity declaring
 * {@code @Table(createdAt = true, updatedAt = true)} with no timestamp field, no {@code @Attribute} and
 * no hook of its own for either column, driven through the real handler-generated glue and the
 * {@code EntityAccess}/{@code CrudExecutor} write path. {@link AuditedItem} itself is
 * untouched by this Task and stays the oracle for hand-written hooks; its own
 * flags-off {@code created_at}/{@code updated_at} {@code @Attribute}s are a load-bearing regression
 * case that both carry fixes for, exercised by {@link LifecycleHooksIT}, not repeated here.
 */
@ExtendWith(SchemaResetExtension.class)
class BuiltInRowTimestampsIT {

    /**
     * Scenario 1: a fresh {@code save} stamps both columns with ONE identical instant, and both
     * survive a read-back from the database UNCHANGED — equality, not tolerance, since the write path
     * truncates to microseconds (the PostgreSQL {@code timestamp} resolution) precisely so this holds
     * (own contract, {@code CrudExecutorTimestampTest}).
     */
    @Test
    void insertStampsBothColumnsWithOneEqualInstantThatRoundTripsUnchanged(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            StampedAuditedItem item = new StampedAuditedItem("first");

            item.save();
            Long id = item.id();
            assertThat(id).isNotNull();

            Instant createdAt = item.createdAt();
            Instant updatedAt = item.updatedAt();
            assertThat(createdAt).isNotNull();
            assertThat(updatedAt).isNotNull();
            assertThat(createdAt).isEqualTo(updatedAt);

            String physicalTable = SampleDatabaseConfigs.stampedAuditedItemPhysicalTableName();
            assertThat(readInstantColumn(rawConnection, physicalTable, id, "created_at")).isEqualTo(createdAt);
            assertThat(readInstantColumn(rawConnection, physicalTable, id, "updated_at")).isEqualTo(updatedAt);
        }
    }

    /**
     * Scenario 2: a second {@code save()} (the UPDATE branch) leaves {@code createdAt} untouched and
     * advances {@code updatedAt} strictly forward.
     */
    @Test
    void secondSaveLeavesCreatedAtUnchangedAndAdvancesUpdatedAt() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            StampedAuditedItem item = new StampedAuditedItem("first");
            item.save();
            Instant firstCreatedAt = item.createdAt();
            Instant firstUpdatedAt = item.updatedAt();

            item.setName("second");
            item.save();

            assertThat(item.createdAt()).isEqualTo(firstCreatedAt);
            assertThat(item.updatedAt()).isAfter(firstUpdatedAt);
        }
    }

    /**
     * Scenario 3: {@link StampedAuditedItem}'s own {@code @BeforeUpdate} hook computes {@code
     * changedAttributes(old, this)} BEFORE the framework stamps either column, so its result never
     * carries {@code created_at}/{@code updated_at} — only what the caller itself changed.
     */
    @Test
    void changedAttributesNeverReportsTheFrameworkOwnedTimestampColumns() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            StampedAuditedItem item = new StampedAuditedItem("original");
            item.save();

            item.setName("renamed");
            item.save();

            Set<String> changed = item.lastChangedAttributes();
            assertThat(changed).isEqualTo(Set.of("name"));
            assertThat(changed).doesNotContain("created_at", "updated_at");

            // A second update with no field mutated in between: still no timestamp leakage.
            item.save();
            assertThat(item.lastChangedAttributes()).isEmpty();
        }
    }

    /**
     * Scenario 4: the reconciled schema carries both physical columns, and both are {@code NOT NULL}.
     */
    @Test
    void reconciledSchemaCarriesBothColumnsAsNotNull(@NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            String physicalTable = SampleDatabaseConfigs.stampedAuditedItemPhysicalTableName();

            assertThat(columnIsNotNull(rawConnection, physicalTable, "created_at")).isTrue();
            assertThat(columnIsNotNull(rawConnection, physicalTable, "updated_at")).isTrue();
        }
    }

    /**
     * Scenario 5: an entity with both flags off ({@link Product}, {@code @Table} with the {@code
     * createdAt}/{@code updatedAt} defaults) is untouched — no {@code created_at}/{@code updated_at}
     * columns in its reconciled schema, and calling {@code createdAt()} throws the addressed "flag not
     * enabled" exception naming the class and the flag, rather than returning {@code null}.
     */
    @Test
    void entityWithBothFlagsOffHasNoColumnsAndThrowsOnCreatedAt(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            String physicalTable = SampleDatabaseConfigs.productPhysicalTableName();

            assertThat(columnExists(rawConnection, physicalTable, "created_at")).isFalse();
            assertThat(columnExists(rawConnection, physicalTable, "updated_at")).isFalse();

            Product product = new Product("Widget", BigDecimal.ONE, 1, true);

            assertThatThrownBy(product::createdAt)
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("Product")
                    .hasMessageContaining("createdAt = true");
        }
    }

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
