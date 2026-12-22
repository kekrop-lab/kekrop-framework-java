package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.it.PostgresItExtension;
import org.kekrop.database.postgres.PostgresDialect;

/**
 * — the live-PostgreSQL proof the fake-connection suites
 * ({@code kekrop-database-core}'s {@code SchemaReconcilerStrictModeTest}) cannot supply: a real,
 * already-populated table's {@link SchemaReconciler#reconcile} outcome actually differs between {@link
 * SchemaChangesMode#STRICT} and {@link SchemaChangesMode#AUTO}, and a refused strict plan genuinely
 * executes nothing against the live database — the existing rows are unchanged, not merely "the fake
 * dialect's {@code ddl} was never called".
 *
 * <p>Same package/seam precedent as {@code NotNullColumnMigrationTripleIT}: exercised through {@code
 * SchemaReconciler}'s own package-private {@code reconcile(Dialect, Connection, KekropDatabaseConfig,
 * List)} test seam, same package (unreachable by an in-doc link from here — a different module's test
 * sources), against a real connection this time.
 */
@ExtendWith(PostgresItExtension.class)
class SchemaReconcilerStrictModeIT {

    private static final PostgresDialect DIALECT = new PostgresDialect();

    @Test
    void aColumnTypeChangeOnAPopulatedTableFailsInStrictModeWithEveryRowIntact(
            @NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE type_change_widget (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, label text)");
            statement.execute("INSERT INTO type_change_widget (label) VALUES ('alpha'), ('bravo')");
        }

        // "label" stays nullable both sides — a type mismatch on a NOT NULL column would
        // additionally
        // fail against PostgreSQL's own NOT NULL enforcement on the freshly re-added column (the
        // exact
        // failure NotNullColumnMigrationTripleIT's own triple exists to sidestep), which would
        // prove
        // nothing about THIS Task's own strict-mode gate specifically.
        AttributeMeta desiredLabel =
                new AttributeMeta("label", ColumnType.INT, -1, -1, -1, false, null);
        TableMeta desired =
                new TableMeta(
                        "type_change_widget", SchemaMode.MANAGED, List.of(desiredLabel), List.of());
        KekropDatabaseConfig strictConfig =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "strict-type-change-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.STRICT);

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                DIALECT, connection, strictConfig, List.of(desired)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("strict")
                .hasMessageContaining("label")
                .hasMessageContaining("change-type");

        // Nothing executed: every pre-existing row survives, unchanged, still readable as the
        // ORIGINAL
        // text values — not merely "row count unchanged", the actual data.
        List<String> labels = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet resultSet =
                        statement.executeQuery(
                                "SELECT label FROM type_change_widget ORDER BY label")) {
            while (resultSet.next()) {
                labels.add(resultSet.getString("label"));
            }
        }
        assertThat(labels)
                .as(
                        "strict refusal must execute nothing — every row survives with its ORIGINAL text value")
                .containsExactly("alpha", "bravo");
    }

    // Pins DATABASE-CORE-RECONCILE-24.
    @Test
    void aTextToJsonbChangeOnAPopulatedTableFailsInStrictModeNamingChangeTypeWithEveryRowIntact(
            @NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE type_change_jsonb (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, doc text)");
            statement.execute(
                    "INSERT INTO type_change_jsonb (doc) VALUES ('{\"a\": 1}'), ('not json')");
        }
        AttributeMeta desiredDoc =
                new AttributeMeta("doc", ColumnType.JSONB, -1, -1, -1, false, null);
        TableMeta desired =
                new TableMeta(
                        "type_change_jsonb", SchemaMode.MANAGED, List.of(desiredDoc), List.of());
        KekropDatabaseConfig strictConfig =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "strict-jsonb-change-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.STRICT);

        assertThatThrownBy(() ->
                        SchemaReconciler.reconcile(
                                DIALECT, connection, strictConfig, List.of(desired)))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("strict")
                .hasMessageContaining("doc")
                .hasMessageContaining("change-type");

        List<String> docs = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet resultSet =
                        statement.executeQuery("SELECT doc FROM type_change_jsonb ORDER BY id")) {
            while (resultSet.next()) {
                docs.add(resultSet.getString("doc"));
            }
        }
        assertThat(docs)
                .as(
                        "no automatic conversion: the refused plan executed nothing, the non-JSON text is intact")
                .containsExactly("{\"a\": 1}", "not json");
    }

    @Test
    void theIdenticalColumnTypeChangeSucceedsInAutoModeExactlyAsBeforeStrictModeExisted(
            @NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE type_change_widget_auto (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, label text)");
            statement.execute(
                    "INSERT INTO type_change_widget_auto (label) VALUES ('alpha'), ('bravo')");
        }

        AttributeMeta desiredLabel =
                new AttributeMeta("label", ColumnType.INT, -1, -1, -1, false, null);
        TableMeta desired =
                new TableMeta(
                        "type_change_widget_auto",
                        SchemaMode.MANAGED,
                        List.of(desiredLabel),
                        List.of());
        KekropDatabaseConfig autoConfig =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "auto-type-change-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.AUTO);

        // The proof: AUTO executes the identical drop + recreate plan without refusing — today's
        // behaviour, unaffected by strict mode's existence.
        assertThatCode(() ->
                        SchemaReconciler.reconcile(
                                DIALECT, connection, autoConfig, List.of(desired)))
                .doesNotThrowAnyException();

        // The rows themselves survive (the id column, and the table itself, are untouched) but the
        // recreated "label" column carries no data — drop + recreate loses it, exactly as
        // always accepted.
        try (Statement statement = connection.createStatement();
                ResultSet resultSet =
                        statement.executeQuery("SELECT count(*) FROM type_change_widget_auto")) {
            assertThat(resultSet.next()).isTrue();
            assertThat(resultSet.getLong(1))
                    .as("the rows themselves survive drop + recreate")
                    .isEqualTo(2L);
        }
        try (Statement statement = connection.createStatement();
                ResultSet resultSet =
                        statement.executeQuery(
                                "SELECT count(*) FROM type_change_widget_auto WHERE label IS NOT NULL")) {
            assertThat(resultSet.next()).isTrue();
            assertThat(resultSet.getLong(1))
                    .as(
                            "the recreated column's own data is genuinely lost, per the accepted "
                                    + "trade-off — never silently converted")
                    .isZero();
        }
    }

    @Test
    void aPopulatedTableGainingTheFrameworkOwnedExternalIdColumnSucceedsInStrictMode(
            @NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE external_id_widget (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, name text NOT NULL)");
            statement.execute(
                    "INSERT INTO external_id_widget (name) VALUES ('alpha'), ('bravo'), ('charlie')");
        }

        AttributeMeta nameAttribute =
                new AttributeMeta("name", ColumnType.TEXT, -1, -1, -1, true, null);
        AttributeMeta externalIdAttribute =
                new AttributeMeta(
                        "external_id",
                        ColumnType.STRING,
                        36,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        false,
                        true,
                        null);
        TableMeta desired =
                new TableMeta(
                        "external_id_widget",
                        SchemaMode.MANAGED,
                        List.of(nameAttribute, externalIdAttribute),
                        List.of());
        KekropDatabaseConfig strictConfig =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "strict-external-id-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.STRICT);

        // The proof: strict mode does NOT refuse this plan — external_id path is framework-owned
        // and exempt from the change-log requirement ('s exemption), even though it
        // adds a NOT NULL column to an already-populated table, exactly the shape strict mode
        // otherwise
        // blocks for a USER column.
        assertThatCode(() ->
                        SchemaReconciler.reconcile(
                                DIALECT, connection, strictConfig, List.of(desired)))
                .doesNotThrowAnyException();

        // Every pre-existing row survives, and every row's own external_id ended up genuinely NOT
        // NULL
        // and unique (the generated-backfill triple's whole point).
        List<String> externalIds = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet resultSet =
                        statement.executeQuery(
                                "SELECT external_id FROM external_id_widget ORDER BY name")) {
            while (resultSet.next()) {
                String externalId = resultSet.getString("external_id");
                assertThat(resultSet.wasNull()).isFalse();
                externalIds.add(externalId);
            }
        }
        assertThat(externalIds).hasSize(3);
        assertThat(externalIds)
                .as("every row's own generated external_id is unique")
                .doesNotHaveDuplicates();
    }

    @Test
    void aPopulatedTableGainingCreatedAtAndUpdatedAtColumnsSucceedsInStrictMode(
            @NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE timestamp_widget (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, name text NOT NULL)");
            statement.execute(
                    "INSERT INTO timestamp_widget (name) VALUES ('alpha'), ('bravo'), ('charlie')");
        }

        AttributeMeta nameAttribute =
                new AttributeMeta("name", ColumnType.TEXT, -1, -1, -1, true, null);
        AttributeMeta createdAtAttribute =
                new AttributeMeta(
                        "created_at",
                        ColumnType.TIMESTAMP,
                        -1,
                        -1,
                        -1,
                        true,
                        null,
                        true,
                        false,
                        null);
        AttributeMeta updatedAtAttribute =
                new AttributeMeta(
                        "updated_at",
                        ColumnType.TIMESTAMP,
                        -1,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        true,
                        null);
        TableMeta desired =
                new TableMeta(
                        "timestamp_widget",
                        SchemaMode.MANAGED,
                        List.of(nameAttribute, createdAtAttribute, updatedAtAttribute),
                        List.of());
        KekropDatabaseConfig strictConfig =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "strict-timestamp-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.STRICT);

        // The proof: strict mode does NOT refuse this plan — created_at/updated_at path is
        // framework-owned and exempt from the change-log requirement ('s exemption),
        // exactly like external_id, even though it adds two NOT NULL columns to an
        // already-populated
        // table — the exact shape strict mode otherwise blocks for a USER column.
        assertThatCode(() ->
                        SchemaReconciler.reconcile(
                                DIALECT, connection, strictConfig, List.of(desired)))
                .doesNotThrowAnyException();

        // Every pre-existing row survives, and every row's own created_at/updated_at ended up
        // genuinely
        // NOT NULL — backfilled with the database's own clock (the generated-backfill triple's
        // whole
        // point), never a Java-side Instant.now() value.
        int rowCount = 0;
        try (Statement statement = connection.createStatement();
                ResultSet resultSet =
                        statement.executeQuery(
                                "SELECT created_at, updated_at FROM timestamp_widget ORDER BY name")) {
            while (resultSet.next()) {
                rowCount++;
                assertThat(resultSet.getTimestamp("created_at")).isNotNull();
                assertThat(resultSet.wasNull()).isFalse();
                assertThat(resultSet.getTimestamp("updated_at")).isNotNull();
                assertThat(resultSet.wasNull()).isFalse();
            }
        }
        assertThat(rowCount).isEqualTo(3);
    }

    @Test
    void aPopulatedTableGainingOnlyTheCreatedAtColumnSucceedsInStrictMode(
            @NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE created_at_only_widget (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, name text NOT NULL)");
            statement.execute(
                    "INSERT INTO created_at_only_widget (name) VALUES ('alpha'), ('bravo')");
        }

        AttributeMeta nameAttribute =
                new AttributeMeta("name", ColumnType.TEXT, -1, -1, -1, true, null);
        AttributeMeta createdAtAttribute =
                new AttributeMeta(
                        "created_at",
                        ColumnType.TIMESTAMP,
                        -1,
                        -1,
                        -1,
                        true,
                        null,
                        true,
                        false,
                        null);
        TableMeta desired =
                new TableMeta(
                        "created_at_only_widget",
                        SchemaMode.MANAGED,
                        List.of(nameAttribute, createdAtAttribute),
                        List.of());
        KekropDatabaseConfig strictConfig =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "strict-created-at-only-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.STRICT);

        // The proof: created_at ALONE (no updated_at alongside it) takes the same exempt path — the
        // dispatch in SchemaReconciler#diffColumns is an OR over the two markers, never a pair
        // check.
        assertThatCode(() ->
                        SchemaReconciler.reconcile(
                                DIALECT, connection, strictConfig, List.of(desired)))
                .doesNotThrowAnyException();

        int rowCount = 0;
        try (Statement statement = connection.createStatement();
                ResultSet resultSet =
                        statement.executeQuery(
                                "SELECT created_at FROM created_at_only_widget ORDER BY name")) {
            while (resultSet.next()) {
                rowCount++;
                assertThat(resultSet.getTimestamp("created_at")).isNotNull();
                assertThat(resultSet.wasNull()).isFalse();
            }
        }
        assertThat(rowCount).isEqualTo(2);
    }

    @Test
    void aPopulatedTableGainingOnlyTheUpdatedAtColumnSucceedsInStrictMode(
            @NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE updated_at_only_widget (id bigint GENERATED ALWAYS AS IDENTITY "
                            + "PRIMARY KEY, name text NOT NULL)");
            statement.execute(
                    "INSERT INTO updated_at_only_widget (name) VALUES ('alpha'), ('bravo')");
        }

        AttributeMeta nameAttribute =
                new AttributeMeta("name", ColumnType.TEXT, -1, -1, -1, true, null);
        AttributeMeta updatedAtAttribute =
                new AttributeMeta(
                        "updated_at",
                        ColumnType.TIMESTAMP,
                        -1,
                        -1,
                        -1,
                        true,
                        null,
                        false,
                        true,
                        null);
        TableMeta desired =
                new TableMeta(
                        "updated_at_only_widget",
                        SchemaMode.MANAGED,
                        List.of(nameAttribute, updatedAtAttribute),
                        List.of());
        KekropDatabaseConfig strictConfig =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://unused",
                        null,
                        null,
                        PostgresDialect.NAME,
                        "strict-updated-at-only-it",
                        "",
                        1,
                        true,
                        SchemaChangesMode.STRICT);

        // The proof: updated_at ALONE (no created_at alongside it) takes the same exempt path.
        assertThatCode(() ->
                        SchemaReconciler.reconcile(
                                DIALECT, connection, strictConfig, List.of(desired)))
                .doesNotThrowAnyException();

        int rowCount = 0;
        try (Statement statement = connection.createStatement();
                ResultSet resultSet =
                        statement.executeQuery(
                                "SELECT updated_at FROM updated_at_only_widget ORDER BY name")) {
            while (resultSet.next()) {
                rowCount++;
                assertThat(resultSet.getTimestamp("updated_at")).isNotNull();
                assertThat(resultSet.wasNull()).isFalse();
            }
        }
        assertThat(rowCount).isEqualTo(2);
    }
}
