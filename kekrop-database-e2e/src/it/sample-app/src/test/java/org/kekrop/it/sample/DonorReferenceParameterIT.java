package org.kekrop.it.sample;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.it.sample.donorref.DonorRefEntry;
import org.kekrop.it.sample.donorref.DonorRefEntryName;
import org.kekrop.it.sample.donorref.DonorRefShelf;
import org.kekrop.it.sample.donorref.DonorRefShelfName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The standing end-to-end oracle of a generic {@code @TableSuperclass} whose {@code @Attribute} carries
 * {@code referencesParameter}, against a real PostgreSQL through the real plugin and handler:
 * {@link org.kekrop.it.sample.donorref.DonorRefNameBase} is bound by {@link DonorRefEntryName} to
 * {@link DonorRefEntry} and by {@link DonorRefShelfName} to {@link DonorRefShelf}, and
 * {@link org.kekrop.it.sample.donorref.DonorRefEntryBase} is bound by {@link DonorRefEntry} to itself.
 */
@ExtendWith(SchemaResetExtension.class)
class DonorReferenceParameterIT {

    private static final String PREFIX = KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX;

    private static final String ENTRY = PREFIX + "donor_ref_entry";
    private static final String SHELF = PREFIX + "donor_ref_shelf";
    private static final String ENTRY_NAME = PREFIX + "donor_ref_entry_name";
    private static final String SHELF_NAME = PREFIX + "donor_ref_shelf_name";

    /** One foreign-key constraint as the catalog reports it: its oid, column and referenced table. */
    private record ForeignKey(long oid, @NotNull String column, @NotNull String referencedTable) {
    }

    // Pins DATABASE-E2E-SAMPLE-18
    @Test
    void eachSubclassTableGetsAForeignKeyToItsOwnBoundTable(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            assertThat(foreignKeys(rawConnection, ENTRY_NAME))
                    .extracting(ForeignKey::column, ForeignKey::referencedTable)
                    .containsExactly(tuple("entry_id", ENTRY));
            assertThat(foreignKeys(rawConnection, SHELF_NAME))
                    .extracting(ForeignKey::column, ForeignKey::referencedTable)
                    .containsExactly(tuple("entry_id", SHELF));
        }
    }

    // Pins DATABASE-E2E-SAMPLE-19
    @Test
    void theSelfReferenceBecomesAForeignKeyOnTheEntitysOwnTable(@NotNull Connection rawConnection)
            throws SQLException {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            assertThat(foreignKeys(rawConnection, ENTRY))
                    .extracting(ForeignKey::column, ForeignKey::referencedTable)
                    .containsExactly(tuple("parent_id", ENTRY));
        }
    }

    // Pins DATABASE-E2E-SAMPLE-20
    @Test
    void aReferenceToAnExistingBoundRowIsAccepted() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            DonorRefEntry root = new DonorRefEntry("root");
            root.save();
            DonorRefEntry child = new DonorRefEntry("child");
            child.setParentId(root.id());
            child.save();
            DonorRefEntryName name = new DonorRefEntryName(root.id(), "named");

            name.save();

            assertThat(name.id()).isNotNull();
            assertThat(child.id()).isNotNull();
        }
    }

    // Pins DATABASE-E2E-SAMPLE-21
    @Test
    void aDanglingBoundReferenceIsRefusedWithAForeignKeyViolation() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            DonorRefEntryName dangling = new DonorRefEntryName(999_999L, "dangling");

            assertThatThrownBy(dangling::save)
                    .isInstanceOf(KekropDatabaseException.class)
                    .cause()
                    .isInstanceOf(SQLException.class)
                    .extracting(cause -> ((SQLException) cause).getSQLState())
                    .isEqualTo("23503");
        }
    }

    // Pins DATABASE-E2E-SAMPLE-22
    @Test
    void aReferenceIsCheckedAgainstTheTableTheSubclassBindsNotAnotherOne() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            DonorRefEntry entry = new DonorRefEntry("only-in-entry-table");
            entry.save();
            DonorRefShelfName wrongTable = new DonorRefShelfName(entry.id(), "id exists, but only in entry");

            assertThatThrownBy(wrongTable::save)
                    .isInstanceOf(KekropDatabaseException.class)
                    .cause()
                    .extracting(cause -> ((SQLException) cause).getSQLState())
                    .isEqualTo("23503");
        }
    }

    // Pins DATABASE-E2E-SAMPLE-23
    @Test
    void aDanglingSelfReferenceIsRefusedWithAForeignKeyViolation() {
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            DonorRefEntry orphan = new DonorRefEntry("orphan");
            orphan.setParentId(999_999L);

            assertThatThrownBy(orphan::save)
                    .isInstanceOf(KekropDatabaseException.class)
                    .cause()
                    .extracting(cause -> ((SQLException) cause).getSQLState())
                    .isEqualTo("23503");
        }
    }

    /**
     * A second reconciliation over the converged schema plans nothing: every foreign key keeps its
     * catalog oid, so none was dropped and re-created.
     */
    // Pins DATABASE-E2E-SAMPLE-24, DATABASE-INHERITANCE-14
    @Test
    void aSecondReconciliationLeavesEveryForeignKeyUntouched(@NotNull Connection rawConnection)
            throws SQLException {
        List<ForeignKey> first = new ArrayList<>();
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            for (String table : List.of(ENTRY, ENTRY_NAME, SHELF_NAME)) {
                first.addAll(foreignKeys(rawConnection, table));
            }
        }
        assertThat(first).hasSize(3);

        List<ForeignKey> second = new ArrayList<>();
        try (KekropDatabase ignored = KekropDatabase.open(SampleDatabaseConfigs.fromEnvironment())) {
            for (String table : List.of(ENTRY, ENTRY_NAME, SHELF_NAME)) {
                second.addAll(foreignKeys(rawConnection, table));
            }
        }

        assertThat(second).containsExactlyElementsOf(first);
    }

    private static @NotNull List<ForeignKey> foreignKeys(@NotNull Connection connection, @NotNull String table)
            throws SQLException {
        String sql = "SELECT c.oid::bigint AS oid, a.attname, c.confrelid::regclass::text AS referenced "
                + "FROM pg_constraint c JOIN pg_attribute a "
                + "ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1] "
                + "WHERE c.contype = 'f' AND c.conrelid = ?::regclass ORDER BY a.attname";
        List<ForeignKey> result = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    result.add(new ForeignKey(resultSet.getLong("oid"), resultSet.getString("attname"),
                            resultSet.getString("referenced")));
                }
            }
        }
        return result;
    }
}
