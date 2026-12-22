package org.kekrop.it.sample;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropTableController;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The standing end-to-end oracle for the built-in external id against a real
 * PostgreSQL — {@link ExternalIdEntity} (own {@code @Table(externalId = true)} flag) and {@link
 * ExternalIdGadgetEntity} ({@code externalId} inherited from {@link ExternalIdDonor}), driven through
 * the real handler-generated glue and the {@code EntityAccess}/{@code CrudExecutor} write path.
 * {@link Product} (both built-in flags at their default) stays the oracle for "flag off is
 * untouched" (mirroring {@link BuiltInRowTimestampsIT}).
 */
@ExtendWith(SchemaResetExtension.class)
class BuiltInExternalIdIT {

    /** RFC 9562 canonical 36-char lowercase hyphenated form, version nibble {@code 7}, variant {@code 10xx}. */
    private static final Pattern UUID_V7_PATTERN =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$");

    /**
     * Scenario 1: a fresh {@code save()} stamps {@code externalId()} with a valid canonical UUIDv7, and
     * the in-memory value equals what was actually written to the {@code external_id} column.
     */
    // Pins DATABASE-E2E-SAMPLE-7
    @Test
    void insertStampsAValidUuidV7ThatEqualsTheStoredColumn(@NotNull Connection rawConnection) throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            ExternalIdEntity entity = new ExternalIdEntity("first");
            entity.save();
            Long id = entity.id();
            assertThat(id).isNotNull();

            String externalId = entity.externalId();
            assertThat(externalId).isNotNull();
            assertThat(UUID_V7_PATTERN.matcher(externalId).matches())
                    .as("externalId '" + externalId + "' must be a canonical lowercase UUIDv7").isTrue();

            String physicalTable = SampleDatabaseConfigs.externalIdEntityPhysicalTableName();
            assertThat(readExternalId(rawConnection, physicalTable, id)).isEqualTo(externalId);
        }
    }

    /**
     * Scenario 2: an UPDATE never changes {@code external_id} — the same value survives a second {@code
     * save()} that mutates an ordinary attribute.
     */
    // Pins DATABASE-E2E-SAMPLE-8
    @Test
    void secondSaveNeverChangesTheExternalId() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            ExternalIdEntity entity = new ExternalIdEntity("first");
            entity.save();
            String firstExternalId = entity.externalId();

            entity.setLabel("second");
            entity.save();

            assertThat(entity.externalId()).isEqualTo(firstExternalId);
        }
    }

    /**
     * {@link ExternalIdEntity}'s own {@code @BeforeUpdate} hook computes {@code changedAttributes(old,
     * this)} before the framework ever touches the row; since {@code external_id} is never rewritten on
     * UPDATE at all, its result never carries {@code external_id} either way.
     */
    // Pins DATABASE-E2E-SAMPLE-9
    @Test
    void changedAttributesNeverReportsTheFrameworkOwnedExternalIdColumn() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            ExternalIdEntity entity = new ExternalIdEntity("original");
            entity.save();

            entity.setLabel("renamed");
            entity.save();

            assertThat(entity.lastChangedAttributes()).isEqualTo(Set.of("label"));
            assertThat(entity.lastChangedAttributes()).doesNotContain("external_id");
        }
    }

    /**
     * Scenario 3: lookup by external id returns the entity; an unknown value returns empty; the lookup
     * on a table without the flag ({@link Product}) fails fast, naming the entity class and the flag.
     */
    // Pins DATABASE-E2E-SAMPLE-10
    @Test
    void lookupByExternalIdWorksAndFailsFastWhenTheFlagIsOff() {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<ExternalIdEntity> table = db.table(ExternalIdEntity.class);

            ExternalIdEntity entity = new ExternalIdEntity("only");
            entity.save();
            String externalId = entity.externalId();

            ExternalIdEntity found = table.getByExternalId(externalId).orElseThrow();
            assertThat(found.id()).isEqualTo(entity.id());
            assertThat(found.getLabel()).isEqualTo("only");

            assertThat(table.getByExternalId("018f9a1a-0000-7000-8000-000000000000")).isEmpty();

            KekropTableController<Product> productTable = db.table(Product.class);
            assertThatThrownBy(() -> productTable.getByExternalId(externalId))
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("Product")
                    .hasMessageContaining("externalId");
        }
    }

    /**
     * Scenario 4: the unique index exists (checked against the catalog) and is enforced — a raw JDBC
     * write that forces a second row's {@code external_id} to collide with an already-persisted one is
     * rejected by the database itself, never by the framework, since the framework never accepts a
     * caller-supplied value in the first place.
     */
    // Pins DATABASE-E2E-SAMPLE-11
    @Test
    void theUniqueIndexExistsAndIsEnforced(@NotNull Connection rawConnection) throws SQLException {
        String physicalTable = SampleDatabaseConfigs.externalIdEntityPhysicalTableName();
        String externalIdOfFirst;
        Long secondId;
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            ExternalIdEntity first = new ExternalIdEntity("first");
            first.save();
            externalIdOfFirst = first.externalId();

            ExternalIdEntity second = new ExternalIdEntity("second");
            second.save();
            secondId = second.id();

            assertThat(second.externalId()).isNotEqualTo(externalIdOfFirst);
        }

        assertThat(uniqueIndexExists(rawConnection, physicalTable, "external_id")).isTrue();

        String sql = "UPDATE " + physicalTable + " SET external_id = ? WHERE id = ?";
        try (PreparedStatement statement = rawConnection.prepareStatement(sql)) {
            statement.setString(1, externalIdOfFirst);
            statement.setLong(2, secondId);
            assertThatThrownBy(statement::executeUpdate).isInstanceOf(SQLException.class);
        }
    }

    /**
     * Scenario 5 (backfill): a table created and populated WITHOUT the column (raw SQL, standing in for
     * a pre-upgrade table), then reconciled by an {@link ExternalIdEntity} whose flag is already on,
     * gets a distinct valid UUIDv7 in every pre-existing row, the column ends up {@code NOT NULL}, and
     * the unique index is present.
     */
    // Pins DATABASE-E2E-SAMPLE-12
    @Test
    void backfillGivesEveryPreExistingRowADistinctValidUuidV7AndEndsNotNullWithAUniqueIndex(
            @NotNull Connection rawConnection) throws SQLException {
        String physicalTable = SampleDatabaseConfigs.externalIdEntityPhysicalTableName();
        try (Statement statement = rawConnection.createStatement()) {
            statement.execute("CREATE TABLE " + physicalTable + " (id bigint GENERATED ALWAYS AS IDENTITY "
                    + "PRIMARY KEY, label varchar(100) NOT NULL, version bigint)");
            statement.execute("INSERT INTO " + physicalTable + " (label) VALUES ('alpha'), ('bravo'), ('charlie')");
        }
        assertThat(columnExists(rawConnection, physicalTable, "external_id")).isFalse();

        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            // Reconciliation ran on open(); nothing further to do here.
        }

        assertThat(columnIsNotNull(rawConnection, physicalTable, "external_id")).isTrue();
        assertThat(uniqueIndexExists(rawConnection, physicalTable, "external_id")).isTrue();

        Set<String> backfilledIds = new HashSet<>();
        try (Statement statement = rawConnection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT label, external_id FROM " + physicalTable + " ORDER BY label")) {
            while (resultSet.next()) {
                String externalId = resultSet.getString("external_id");
                assertThat(externalId).as("label '" + resultSet.getString("label") + "'").isNotNull();
                assertThat(UUID_V7_PATTERN.matcher(externalId).matches())
                        .as("externalId '" + externalId + "' must be a canonical lowercase UUIDv7").isTrue();
                backfilledIds.add(externalId);
            }
        }
        assertThat(backfilledIds).as("every pre-existing row gets its OWN distinct value").hasSize(3);
    }

    /**
     * Scenario 6: {@link ExternalIdGadgetEntity} declares no {@code @Table(externalId = ...)} of its
     * own — the flag reaches it purely through {@link ExternalIdDonor}'s {@code
     * @TableSuperclass(externalId = true)}, monotone-OR-resolved. Proven the same way as {@link
     * ExternalIdEntity}'s own flag: a valid UUIDv7 is stamped on INSERT and survives an UPDATE, AND the
     * donor-contributed column/unique index physically exist on the subclass's OWN table — the same
     * column-level proof {@link #insertStampsAValidUuidV7ThatEqualsTheStoredColumn(Connection)} already
     * gives the entity-declared-flag case, given here for the donor-declared-flag case too.
     */
    // Pins DATABASE-E2E-SAMPLE-13
    @Test
    void aTableSuperclassDonorGivesTheColumnToItsTableSubclass(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase db = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            KekropTableController<ExternalIdGadgetEntity> table = db.table(ExternalIdGadgetEntity.class);

            ExternalIdGadgetEntity entity = new ExternalIdGadgetEntity("sku-1");
            entity.save();
            String externalId = entity.externalId();
            assertThat(externalId).isNotNull();
            assertThat(UUID_V7_PATTERN.matcher(externalId).matches()).isTrue();

            entity.save();
            assertThat(entity.externalId()).isEqualTo(externalId);

            assertThat(table.getByExternalId(externalId).orElseThrow().getSku()).isEqualTo("sku-1");

            String physicalTable = SampleDatabaseConfigs.externalIdGadgetEntityPhysicalTableName();
            assertThat(columnIsNotNull(rawConnection, physicalTable, "external_id")).isTrue();
            assertThat(uniqueIndexExists(rawConnection, physicalTable, "external_id")).isTrue();
            assertThat(readExternalId(rawConnection, physicalTable, entity.id())).isEqualTo(externalId);
        }
    }

    /**
     * Scenario 7: an entity with the flag off ({@link Product}) is untouched — no {@code external_id}
     * column, no unique index on it, and calling {@code externalId()} throws the addressed "flag not
     * enabled" exception naming the class and the flag, rather than returning {@code null}.
     */
    // Pins DATABASE-E2E-SAMPLE-14
    @Test
    void entityWithTheFlagOffHasNoColumnNoIndexAndThrowsOnExternalId(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            String physicalTable = SampleDatabaseConfigs.productPhysicalTableName();

            assertThat(columnExists(rawConnection, physicalTable, "external_id")).isFalse();
            assertThat(uniqueIndexExists(rawConnection, physicalTable, "external_id")).isFalse();

            Product product = new Product("Widget", BigDecimal.ONE, 1, true);
            assertThatThrownBy(product::externalId)
                    .isInstanceOf(KekropDatabaseException.class)
                    .hasMessageContaining("Product")
                    .hasMessageContaining("externalId = true");
        }
    }

    private static @NotNull String readExternalId(@NotNull Connection connection, @NotNull String table,
                                                    @NotNull Long id) throws SQLException {
        try (PreparedStatement statement =
                     connection.prepareStatement("SELECT external_id FROM " + table + " WHERE id = ?")) {
            statement.setLong(1, id);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).isTrue();
                String value = resultSet.getString("external_id");
                assertThat(value).isNotNull();
                return value;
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

    private static boolean uniqueIndexExists(@NotNull Connection connection, @NotNull String tableName,
                                              @NotNull String columnName) throws SQLException {
        String sql = "SELECT indexdef FROM pg_indexes WHERE schemaname = 'public' AND tablename = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tableName);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    String indexDef = resultSet.getString("indexdef");
                    if (indexDef.toUpperCase(Locale.ROOT).contains("UNIQUE")
                            && indexDef.contains("(" + columnName + ")")) {
                        return true;
                    }
                }
                return false;
            }
        }
    }
}
