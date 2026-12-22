package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.it.PostgresItExtension;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * — the live-PostgreSQL proof the migration triple cannot supply against a fake
 * connection: {@link SchemaOperation.AddColumn} (rendered nullable) -&gt; {@link
 * SchemaOperation.BackfillColumn} -&gt; {@link SchemaOperation.SetNotNull}, planned by {@link
 * SchemaReconciler} for a desired {@code NOT NULL} column genuinely absent from an already-populated
 * table with a seed value supplied for it ({@code #planSeededColumnAdd}, exercised here through the
 * package-private {@code reconcile(Dialect, Connection, KekropDatabaseConfig, List, Map)} test seam —
 * same package, same precedent as {@code kekrop-database-core}'s own {@code SchemaReconcilerTest}'s
 * fake-connection coverage (a different module's test sources, unreachable by an in-doc link from here),
 * only against a real database this time).
 *
 * <p>What own unit suite could not show, by its own admission: a plain {@code ADD COLUMN ...
 * NOT NULL} against an already-populated real PostgreSQL table fails outright — no default, and every
 * existing row would violate the constraint the instant it takes effect. The triple exists to sidestep
 * exactly that failure, and this class proves it actually does, on a real connection: every pre-existing
 * row survives with the seeded value, the column ends up genuinely {@code NOT NULL} (verified against
 * {@code pg_catalog}, not merely assumed from a clean exit), and the operation itself does not throw.
 * Contrasted, on the same class, with a brand-new table carrying the identical desired {@code NOT NULL}
 * column and the same seed map: {@code planNewTable} never consults {@code columnSeedValues}, so it
 * takes the single {@link SchemaOperation.CreateTable} path instead — no triple, nothing to backfill.
 */
@ExtendWith(PostgresItExtension.class)
class NotNullColumnMigrationTripleIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    @Test
    void addColumnBackfillSetNotNullTripleAddsAVersionColumnToAnAlreadyPopulatedTableWithoutFailing(
            @NotNull Connection connection) throws SQLException {
        // A table that predates the version column: created and populated WITHOUT it, exactly the
        // shape
        // of a real pre-upgrade table.
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE legacy_widget (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, name text NOT NULL)");
            statement.execute(
                    "INSERT INTO legacy_widget (name) VALUES ('alpha'), ('bravo'), ('charlie')");
        }

        AttributeMeta nameAttribute =
                new AttributeMeta("name", ColumnType.TEXT, -1, -1, -1, true, null);
        AttributeMeta versionAttribute =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        TableMeta desired =
                new TableMeta(
                        "legacy_widget",
                        SchemaMode.MANAGED,
                        List.of(nameAttribute, versionAttribute),
                        List.of());
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "not-null-migration-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.AUTO);
        Map<SchemaReconciler.ColumnSeedKey, Object> seeds =
                Map.of(new SchemaReconciler.ColumnSeedKey("legacy_widget", versionAttribute), 1L);

        // The proof: this does not throw. Without the triple, a plain "ADD COLUMN version BIGINT
        // NOT
        // NULL" against three already-populated rows with no default is rejected outright by
        // PostgreSQL.
        assertThatCode(() ->
                        SchemaReconciler.reconcile(
                                DIALECT, connection, config, List.of(desired), seeds))
                .doesNotThrowAnyException();

        // Every pre-existing row survived, seeded with the supplied version value — not merely
        // "some
        // rows", every row named explicitly.
        List<String> names = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet resultSet =
                        statement.executeQuery(
                                "SELECT name, version FROM legacy_widget ORDER BY name")) {
            while (resultSet.next()) {
                names.add(resultSet.getString("name"));
                assertThat(resultSet.getLong("version")).isEqualTo(1L);
                assertThat(resultSet.wasNull()).isFalse();
            }
        }
        assertThat(names).containsExactly("alpha", "bravo", "charlie");

        // The column ends up genuinely NOT NULL — the distinguishing final state the triple exists
        // to
        // reach, checked directly against the catalog rather than assumed from the absence of an
        // error.
        assertThat(isColumnNotNull(connection, "legacy_widget", "version"))
                .as("version column must end up NOT NULL after the triple")
                .isTrue();
    }

    @Test
    void aBrandNewTableWithTheSameNotNullVersionColumnTakesTheSingleCreateTablePathInstead(
            @NotNull Connection connection) throws SQLException {
        AttributeMeta versionAttribute =
                new AttributeMeta("version", ColumnType.LONG, -1, -1, -1, true, null);
        TableMeta desired =
                new TableMeta(
                        "fresh_widget", SchemaMode.MANAGED, List.of(versionAttribute), List.of());
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "not-null-migration-fresh-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.AUTO);
        // Same seed map as the populated-table test above — deliberately irrelevant here:
        // planNewTable
        // never consults columnSeedValues, so it must have no effect on a table that does not yet
        // exist.
        Map<SchemaReconciler.ColumnSeedKey, Object> seeds =
                Map.of(new SchemaReconciler.ColumnSeedKey("fresh_widget", versionAttribute), 1L);

        SchemaReconciler.reconcile(DIALECT, connection, config, List.of(desired), seeds);

        assertThat(isColumnNotNull(connection, "fresh_widget", "version"))
                .as("a brand-new table's column is created already NOT NULL, no triple needed")
                .isTrue();
        try (Statement statement = connection.createStatement();
                ResultSet resultSet = statement.executeQuery("SELECT count(*) FROM fresh_widget")) {
            assertThat(resultSet.next()).isTrue();
            assertThat(resultSet.getLong(1))
                    .as("no rows exist to backfill on a brand-new table")
                    .isZero();
        }
    }

    private static boolean isColumnNotNull(
            @NotNull Connection connection, @NotNull String table, @NotNull String column)
            throws SQLException {
        String sql =
                "SELECT attnotnull FROM pg_catalog.pg_attribute "
                        + "WHERE attrelid = ?::regclass AND attname = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            statement.setString(2, column);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertThat(resultSet.next()).isTrue();
                return resultSet.getBoolean("attnotnull");
            }
        }
    }
}
