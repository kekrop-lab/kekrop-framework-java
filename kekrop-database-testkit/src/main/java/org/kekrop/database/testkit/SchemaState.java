package org.kekrop.database.testkit;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.changelog.ChangeLogRunner;

/**
 * The JVM-wide schema records of the fixture, the schema fingerprint and the data reset
 * ({@code DATABASE-TESTKIT-FIXTURE-14}, {@code DATABASE-TESTKIT-FINGERPRINT-1} to {@code -3},
 * {@code DATABASE-TESTKIT-DATARESET-1}, {@code DATABASE-TESTKIT-DATARESET-2}).
 *
 * <p>Package-private: the public surface of the testkit does not change.
 */
final class SchemaState {

    /**
     * The record key: classes share one schema record only when all three components are equal, because
     * together they name the one physical schema a fixture builds.
     *
     * @param jdbcUrl         the JDBC URL of the database the schema lives in
     * @param databaseName    the registry name the fixture opens its {@code KekropDatabase} under
     * @param tableNamePrefix the runtime table-name prefix, which also names the history table
     */
    record Key(
            @NotNull String jdbcUrl,
            @NotNull String databaseName,
            @NotNull String tableNamePrefix) {}

    /** One fingerprint per key for the whole JVM; concurrent-safe, though the fixture runs single-threaded. */
    private static final @NotNull Map<Key, String> RECORDS = new ConcurrentHashMap<>();

    /**
     * One query, whatever the table count: every line below is one catalog fact, the lines are sorted
     * (so the result never depends on catalog scan order) and hashed. The second column says whether the
     * history table exists, because its rows can only be read with a table name that exists. Parameter
     * 1: the history table as a quoted, schema-qualified {@code regclass} text.
     */
    private static final @NotNull String CATALOG_QUERY =
            """
            WITH ns AS (SELECT 'public'::regnamespace AS oid),
            lines AS (
                SELECT 'rel|' || c.relname || '|' || c.relkind::text AS line
                  FROM pg_class c, ns WHERE c.relnamespace = ns.oid
                UNION ALL
                SELECT 'col|' || c.relname || '|' || a.attname || '|' || format_type(a.atttypid, a.atttypmod)
                       || '|' || a.attnotnull || '|' || a.attidentity::text || '|' || a.attgenerated::text
                       || '|' || coalesce(pg_get_expr(d.adbin, d.adrelid), '')
                  FROM pg_class c
                  JOIN ns ON c.relnamespace = ns.oid
                  JOIN pg_attribute a ON a.attrelid = c.oid AND a.attnum > 0 AND NOT a.attisdropped
                  LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
                 WHERE c.relkind IN ('r', 'p', 'v', 'm', 'c', 'f')
                UNION ALL
                SELECT 'con|' || coalesce(c.relname, '') || '|' || k.conname || '|' || pg_get_constraintdef(k.oid)
                  FROM pg_constraint k
                  JOIN ns ON k.connamespace = ns.oid
                  LEFT JOIN pg_class c ON c.oid = k.conrelid
                UNION ALL
                SELECT 'idx|' || indexdef FROM pg_indexes WHERE schemaname = 'public'
                UNION ALL
                SELECT 'typ|' || t.typname || '|' || t.typtype::text || '|' || CASE t.typtype
                           WHEN 'e' THEN (SELECT coalesce(string_agg(e.enumlabel, ',' ORDER BY e.enumsortorder), '')
                                            FROM pg_enum e WHERE e.enumtypid = t.oid)
                           WHEN 'd' THEN format_type(t.typbasetype, t.typtypmod) || '|' || t.typnotnull
                                         || '|' || coalesce(t.typdefault, '')
                                         || '|' || coalesce((SELECT string_agg(pg_get_constraintdef(k.oid), ',' ORDER BY k.conname)
                                                               FROM pg_constraint k WHERE k.contypid = t.oid), '')
                           ELSE '' END
                  FROM pg_type t, ns WHERE t.typnamespace = ns.oid AND t.typtype IN ('e', 'd', 'c')
                UNION ALL
                SELECT 'fn|' || p.prokind::text || '|' || p.oid::regprocedure::text
                  FROM pg_proc p, ns WHERE p.pronamespace = ns.oid
                UNION ALL
                SELECT 'trg|' || pg_get_triggerdef(g.oid)
                  FROM pg_trigger g
                  JOIN pg_class c ON c.oid = g.tgrelid
                  JOIN ns ON c.relnamespace = ns.oid
                 WHERE NOT g.tgisinternal
            )
            SELECT (SELECT md5(coalesce(string_agg(line, E'\\n' ORDER BY line), '')) FROM lines),
                   to_regclass(?) IS NOT NULL
            """;

    private SchemaState() {}

    /**
     * @param key the schema record to look up
     * @return the fingerprint taken after the last full build for {@code key}, or {@code null} when none
     *         is recorded, which obliges the caller to take the full path
     */
    static @Nullable String record(@NotNull Key key) {
        return RECORDS.get(key);
    }

    /**
     * Replaces the record of {@code key}; called only right after a successful full build, so the record
     * always vouches for a schema that was completely built.
     *
     * @param key         the schema record to write
     * @param fingerprint the fingerprint of the freshly built schema, as returned by {@link #fingerprint}
     */
    static void store(@NotNull Key key, @NotNull String fingerprint) {
        RECORDS.put(key, fingerprint);
    }

    /**
     * Removes the record of {@code key}; a no-op when there is none.
     *
     * @param key the schema record to drop
     */
    static void forget(@NotNull Key key) {
        RECORDS.remove(key);
    }

    private static @NotNull String historyTable(@NotNull String tableNamePrefix) {
        return tableNamePrefix + ChangeLogRunner.HISTORY_TABLE_LOGICAL_NAME;
    }

    private static @NotNull String quote(@NotNull String identifier) {
        return '"' + identifier.replace("\"", "\"\"") + '"';
    }

    /**
     * The fingerprint of the {@code public} schema: at most two queries, whatever the table count
     * ({@code DATABASE-TESTKIT-FINGERPRINT-3}). Read-only: it changes nothing in the database. The text
     * is opaque; a caller only compares it for equality.
     *
     * <p>The history table's rows are read by a second query, and only when the table exists, because a
     * row query against a missing table would fail instead of reporting "absent".
     *
     * @param connection      an open connection to the test database; it stays open and its auto-commit
     *                        state is not touched
     * @param tableNamePrefix the runtime table-name prefix, from which the history table's name derives
     * @return the fingerprint: the catalog digest, followed by {@code ":"} and the history digest when
     *         the history table exists
     * @throws SQLException if a query fails; propagated unchanged for the fixture to wrap
     */
    static @NotNull String fingerprint(
            @NotNull Connection connection, @NotNull String tableNamePrefix) throws SQLException {
        String history = quote(historyTable(tableNamePrefix));
        String catalog;
        boolean historyExists;
        try (PreparedStatement statement = connection.prepareStatement(CATALOG_QUERY)) {
            statement.setString(1, "public." + history);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                catalog = rows.getString(1);
                historyExists = rows.getBoolean(2);
            }
        }
        if (!historyExists) {
            return catalog;
        }
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                "SELECT md5(coalesce(string_agg(id || ':' || checksum, E'\\n' ORDER BY id), '')) FROM public."
                                        + history)) {
            rows.next();
            return catalog + ":" + rows.getString(1);
        }
    }

    /**
     * The data reset: one {@code TRUNCATE ... RESTART IDENTITY CASCADE} over every {@code public} table
     * but the history table, which is kept so the next open still finds its history
     * ({@code DATABASE-TESTKIT-DATARESET-2}). Omitted when there is no such table. It changes no schema
     * object, which is what lets the fingerprint stay equal across it.
     *
     * <p>Every table of {@code public} is named, not only those of the prefix, and each name is quoted,
     * so an unusual table name cannot break the statement.
     *
     * @param connection      an open connection to the test database; it stays open and its auto-commit
     *                        state is not touched
     * @param tableNamePrefix the runtime table-name prefix, from which the excluded history table derives
     * @throws SQLException if listing the tables or the truncate fails; propagated unchanged for the
     *                      fixture to wrap
     */
    static void truncateData(@NotNull Connection connection, @NotNull String tableNamePrefix)
            throws SQLException {
        List<String> tables = new ArrayList<>();
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT relname FROM pg_class WHERE relnamespace = 'public'::regnamespace "
                                + "AND relkind IN ('r', 'p') AND relname <> ? ORDER BY relname")) {
            statement.setString(1, historyTable(tableNamePrefix));
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    tables.add("public." + quote(rows.getString(1)));
                }
            }
        }
        if (tables.isEmpty()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "TRUNCATE TABLE " + String.join(", ", tables) + " RESTART IDENTITY CASCADE");
        }
    }
}
