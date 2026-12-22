package org.kekrop.database.it;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.core.metadata.TableMeta;
import org.kekrop.database.core.raw.KekropRow;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * Shared plumbing of the data-reset integration tests: one throwaway entity registered once for the
 * test JVM (the registry is process-wide and has no reset), the fixture factory, and the few raw
 * catalog reads the assertions need.
 */
final class DataResetItSupport {

    /** The logical name of the one entity; the physical table is the fixture's prefix plus this. */
    static final @NotNull String ENTITY = "data_reset_it";

    /** The column the schema-change tests drop. */
    static final @NotNull String DROPPABLE_COLUMN = "note";

    interface DataResetEntity extends KekropEntity {}

    static {
        EntityRegistry.register(
                DataResetEntity.class,
                new TableMeta(
                        ENTITY,
                        SchemaMode.MANAGED,
                        List.of(
                                new AttributeMeta(
                                        "code", ColumnType.STRING, 64, -1, -1, false, null),
                                new AttributeMeta(
                                        DROPPABLE_COLUMN,
                                        ColumnType.STRING,
                                        64,
                                        -1,
                                        -1,
                                        false,
                                        null)),
                        List.of()));
    }

    private DataResetItSupport() {}

    /** A fixture configured like an external consumer would, on this rig's three variables. */
    static @NotNull KekropDatabaseExtension fixture(
            @NotNull String databaseName, @NotNull String prefix) {
        return KekropDatabaseExtension.builder()
                .jdbcUrlVariable(ItDatabaseSettings.ENV_JDBC_URL)
                .userVariable(ItDatabaseSettings.ENV_USER)
                .passwordVariable(ItDatabaseSettings.ENV_PASSWORD)
                .databaseName(databaseName)
                .tableNamePrefix(prefix)
                .build();
    }

    /** The {@code pg_class} oid of a {@code public} relation, or {@code -1} when it does not exist. */
    static long oid(@NotNull KekropDatabaseExtension fixture, @NotNull String relation)
            throws SQLException {
        try (Connection connection = fixture.settings().openConnection();
                PreparedStatement statement =
                        connection.prepareStatement(
                                "SELECT oid FROM pg_class WHERE relname = ? AND relnamespace = 'public'::regnamespace")) {
            statement.setString(1, relation);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getLong(1) : -1L;
            }
        }
    }

    /** The column names of a {@code public} table in ordinal order; empty when it does not exist. */
    static @NotNull List<String> columns(
            @NotNull KekropDatabaseExtension fixture, @NotNull String table) throws SQLException {
        List<String> names = new ArrayList<>();
        try (Connection connection = fixture.settings().openConnection();
                PreparedStatement statement =
                        connection.prepareStatement(
                                "SELECT column_name FROM information_schema.columns "
                                        + "WHERE table_schema = 'public' AND table_name = ? ORDER BY ordinal_position")) {
            statement.setString(1, table);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    names.add(rows.getString(1));
                }
            }
        }
        return names;
    }

    /** The names of every table of the {@code public} schema, sorted. */
    static @NotNull List<String> tables(@NotNull KekropDatabaseExtension fixture)
            throws SQLException {
        List<String> names = new ArrayList<>();
        try (Connection connection = fixture.settings().openConnection();
                Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename")) {
            while (rows.next()) {
                names.add(rows.getString(1));
            }
        }
        return names;
    }

    /** The names of every function of the {@code public} schema, sorted. */
    static @NotNull List<String> functions(@NotNull KekropDatabaseExtension fixture)
            throws SQLException {
        List<String> names = new ArrayList<>();
        try (Connection connection = fixture.settings().openConnection();
                Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT proname FROM pg_proc WHERE pronamespace = 'public'::regnamespace ORDER BY proname")) {
            while (rows.next()) {
                names.add(rows.getString(1));
            }
        }
        return names;
    }

    /** Every row of a history table as one comparable text each, ordered by id. */
    static @NotNull List<String> historyRows(
            @NotNull KekropDatabase database, @NotNull String historyTable) {
        List<String> rows = new ArrayList<>();
        for (KekropRow row :
                database.query(
                        "SELECT id, checksum, baseline FROM " + historyTable + " ORDER BY id")) {
            rows.add(row.get("id") + "|" + row.get("checksum") + "|" + row.get("baseline"));
        }
        return rows;
    }

    /** Inserts one row into the entity table and returns the id the server generated for it. */
    static long insertAndReadId(
            @NotNull KekropDatabase database, @NotNull String prefix, @NotNull String code) {
        String table = prefix + ENTITY;
        database.execute("INSERT INTO " + table + " (code) VALUES (?)", code);
        Long id =
                database.query("SELECT id FROM " + table + " WHERE code = ?", code)
                        .getFirst()
                        .getLong("id");
        if (id == null) {
            throw new IllegalStateException("the generated id of " + table + " is null");
        }
        return id;
    }

    /** How many rows the entity table holds. */
    static long count(@NotNull KekropDatabase database, @NotNull String prefix) {
        Long n =
                database.query("SELECT count(*) AS n FROM " + prefix + ENTITY)
                        .getFirst()
                        .getLong("n");
        return n == null ? -1L : n;
    }
}
