package org.kekrop.it.se.strictmode;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.core.KekropDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The standing end-to-end oracle for the framework-owned column exemption
 * against a real PostgreSQL: {@link SeEvoLegacyMember} opts into {@code externalId},
 * {@code createdAt} and {@code updatedAt} on a table that already holds rows from
 * BEFORE any of the three flags existed — {@code STRICT} mode opens it with no covering entry at all,
 * seeding every pre-existing row exactly the way the runtime reconciler is documented to (generated {@code external_id} backfill, generated {@code created_at}/{@code updated_at}
 * backfill from the database's own clock).
 */
@ExtendWith(SchemaResetExtension.class)
class SeEvoLegacyMemberIT {

    private static final @NotNull Pattern UUID_V7_PATTERN =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$");

    // Pins DATABASE-E2E-EVOLUTION-9
    @Test
    void populatedTableGainingExternalIdAndTimestampsOpensInStrictWithNoEntryAndPreservesExistingRows(
            @NotNull Connection rawConnection) throws SQLException {
        String table = SeEvoDatabaseConfigs.legacyMemberPhysicalTableName();
        try (Statement statement = rawConnection.createStatement()) {
            statement.execute("CREATE TABLE " + table + " (id bigint GENERATED ALWAYS AS IDENTITY "
                    + "PRIMARY KEY, email varchar(200) NOT NULL, version bigint)");
            statement.execute("INSERT INTO " + table + " (email) VALUES "
                    + "('alpha@example.test'), ('bravo@example.test')");
        }

        try (KekropDatabase ignored = KekropDatabase.open(SeEvoDatabaseConfigs.strict("se_evo_legacy_member"))) {
            // Reconciliation ran on open(); nothing further to do here.
        }

        assertThat(columnIsNotNull(rawConnection, table, "external_id")).isTrue();
        assertThat(columnIsNotNull(rawConnection, table, "created_at")).isTrue();
        assertThat(columnIsNotNull(rawConnection, table, "updated_at")).isTrue();
        assertThat(uniqueIndexExists(rawConnection, table, "external_id")).isTrue();

        Set<String> externalIds = new HashSet<>();
        try (Statement statement = rawConnection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT email, external_id, created_at, updated_at FROM " + table + " ORDER BY email")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("email")).isEqualTo("alpha@example.test");
            assertUuidV7AndTimestamps(rs, externalIds);

            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("email")).isEqualTo("bravo@example.test");
            assertUuidV7AndTimestamps(rs, externalIds);
        }
        assertThat(externalIds).as("every pre-existing row must get its OWN distinct external_id").hasSize(2);
    }

    private static void assertUuidV7AndTimestamps(@NotNull ResultSet rs, @NotNull Set<String> externalIds)
            throws SQLException {
        String externalId = rs.getString("external_id");
        assertThat(externalId).isNotNull();
        assertThat(UUID_V7_PATTERN.matcher(externalId).matches())
                .as("externalId '" + externalId + "' must be a canonical lowercase UUIDv7").isTrue();
        externalIds.add(externalId);

        Timestamp createdAt = rs.getTimestamp("created_at");
        Timestamp updatedAt = rs.getTimestamp("updated_at");
        assertThat(createdAt).as("backfilled from the database's own clock").isNotNull();
        assertThat(updatedAt).as("backfilled from the database's own clock").isNotNull();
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
