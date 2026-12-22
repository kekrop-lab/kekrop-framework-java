package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.testkit.ConnectionSettings;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The table of the store against a live PostgreSQL: its name, its shape, its unique index, its creation
 * at startup, the database it lives in, what it never holds, and its survival of a schema
 * reconciliation (the Oracle's case (g)).
 *
 * <p>The table is created by {@code KekropIdempotencyStore.open(...)}, the startup entry the tests use;
 * the columns are read from the catalog by the names the facts give them: route, scope, key, status, a
 * response body, the response headers, the request fingerprint, created-at and keep-until.
 */
// Pins WEB-IDEMPOTENCY-TABLE-1
// Pins WEB-IDEMPOTENCY-TABLE-2
// Pins WEB-IDEMPOTENCY-TABLE-3
// Pins WEB-IDEMPOTENCY-TABLE-4
// Pins WEB-IDEMPOTENCY-TABLE-5
// Pins WEB-IDEMPOTENCY-TABLE-6
// Pins WEB-IDEMPOTENCY-TABLE-7
// Pins DATABASE-CORE-ORPHAN-11
class IdempotencyTableIT {

    @RegisterExtension static final KekropDatabaseExtension DATABASE = ItSupport.extension();

    private static final String ROUTE = "POST /orders";
    private static final Duration KEEP = Duration.ofHours(1);

    private static @NotNull KekropIdempotencyStore openStore(String databaseName) {
        return KekropIdempotencyStore.open(
                new KekropIdempotencyConfig(
                        databaseName,
                        KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS,
                        KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
    }

    private static @NotNull List<String> columnNames(@NotNull String table) {
        return ItSupport.firstColumn(
                DATABASE.settings(),
                "SELECT column_name FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = '"
                        + table
                        + "'");
    }

    private static @NotNull KekropDatabase openSecondDatabase(
            @NotNull String name,
            @NotNull String prefix,
            boolean dropOrphans,
            @NotNull SchemaChangesMode mode) {
        ConnectionSettings settings = DATABASE.settings();
        return KekropDatabase.open(
                new KekropDatabaseConfig(
                        settings.jdbcUrl(),
                        settings.user(),
                        settings.password(),
                        null,
                        name,
                        prefix,
                        2,
                        dropOrphans,
                        mode));
    }

    @Test
    @DisplayName(
            "the table is named the table prefix plus idempotency_key and exists once the store is "
                    + "opened with the table absent")
    void tableIsNamedByPrefixPlusSuffixAndCreatedWhenAbsent() {
        assertThat(ItSupport.tableExists(DATABASE.settings(), ItSupport.KEY_TABLE)).isFalse();

        openStore(null);

        assertThat(ItSupport.tableExists(DATABASE.settings(), ItSupport.KEY_TABLE)).isTrue();
    }

    @Test
    @DisplayName(
            "the table has exactly the columns route, scope, key, status, a response body, the response "
                    + "headers, the request fingerprint, created-at and keep-until, key is a uuid, and Content-Type "
                    + "and Location have no columns of their own")
    void tableHasTheDocumentedColumns() {
        openStore(null);

        List<String> columns = columnNames(ItSupport.KEY_TABLE);

        assertThat(columns).hasSize(9).contains("route", "scope", "key", "status");
        assertThat(columns)
                .as("Content-Type and Location are ordinary stored headers (HEADERS-1)")
                .noneMatch(name -> name.contains("content_type") || name.contains("location"));
        assertThat(
                        ItSupport.firstColumn(
                                DATABASE.settings(),
                                "SELECT data_type FROM information_schema.columns WHERE table_schema = 'public' "
                                        + "AND table_name = '"
                                        + ItSupport.KEY_TABLE
                                        + "' AND column_name = 'key'"))
                .containsExactly("uuid");
    }

    @Test
    @DisplayName("a unique index covers exactly route, scope and key")
    void uniqueIndexCoversRouteScopeAndKey() {
        openStore(null);

        List<String> indexes =
                ItSupport.firstColumn(
                        DATABASE.settings(),
                        "SELECT indexdef FROM pg_indexes WHERE schemaname = 'public' AND tablename = '"
                                + ItSupport.KEY_TABLE
                                + "'");

        assertThat(indexes)
                .as("one of the indexes is a unique one over (route, scope, key)")
                .anySatisfy(definition ->
                        assertThat(definition)
                                .containsIgnoringCase("UNIQUE")
                                .contains("(route, scope, key)"));
    }

    @Test
    @DisplayName(
            "the table holds nothing of the request but the key and a digest of target and body: neither "
                    + "the target nor the body text and no Set-Cookie text is in a stored row")
    void tableNeverHoldsRequestDataOrSetCookie() {
        KekropIdempotencyStore store = openStore(null);
        store.execute(
                ROUTE,
                "alice",
                UUID.randomUUID(),
                KEEP,
                "/orders/42?token=hunter2target",
                "password=hunter2body".getBytes(StandardCharsets.UTF_8),
                () -> ItSupport.response(201, "{\"id\":7}", "application/json", "/orders/7"));

        List<String> columns = columnNames(ItSupport.KEY_TABLE);
        List<String> rows =
                ItSupport.firstColumn(
                        DATABASE.settings(), "SELECT t::text FROM " + ItSupport.KEY_TABLE + " t");

        assertThat(columns)
                .noneMatch(name ->
                        name.contains("cookie")
                                || name.contains("authorization")
                                || name.contains("target")
                                || name.contains("request_body"));
        assertThat(rows)
                .hasSize(1)
                .allSatisfy(row ->
                        assertThat(row)
                                .doesNotContainIgnoringCase("set-cookie")
                                .doesNotContain("hunter2target")
                                .doesNotContain("hunter2body")
                                .doesNotContain("token="));
    }

    @Test
    @DisplayName(
            "a denylisted header the route sets is never stored: no Date or Content-Length text in a "
                    + "stored row, while another header is")
    void tableNeverHoldsADenylistedHeader() {
        KekropIdempotencyStore store = openStore(null);
        ItSupport.execute(
                store,
                ROUTE,
                "alice",
                UUID.randomUUID(),
                KEEP,
                () ->
                        new IdempotentResponse(
                                200,
                                "ok",
                                Map.of(
                                        "Date",
                                        List.of("Thu, 12 Nov 2026 04:45:08 GMT"),
                                        "Content-Length",
                                        List.of("2"),
                                        "X-Kept",
                                        List.of("kept-value")),
                                false));

        List<String> rows =
                ItSupport.firstColumn(
                        DATABASE.settings(), "SELECT t::text FROM " + ItSupport.KEY_TABLE + " t");

        assertThat(rows)
                .hasSize(1)
                .allSatisfy(row ->
                        assertThat(row)
                                .contains("kept-value")
                                .doesNotContainIgnoringCase("Content-Length")
                                .doesNotContain("04:45:08"));
    }

    @Test
    @DisplayName(
            "opening the store a second time uses the existing table as it is: a stored record "
                    + "survives and is replayed")
    void existingTableIsUsedAsItIs() {
        UUID key = UUID.randomUUID();
        IdempotentResponse stored =
                ItSupport.response(201, "{\"id\":7}", "application/json", "/orders/7");
        ItSupport.execute(openStore(null), ROUTE, "alice", key, KEEP, () -> stored);
        AtomicInteger runs = new AtomicInteger();

        IdempotentResponse replay =
                ItSupport.execute(
                        openStore(null),
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            runs.incrementAndGet();
                            return ItSupport.response(200, "must not run", null, null);
                        });

        assertThat(replay).isEqualTo(ItSupport.replayOf(stored));
        assertThat(runs).hasValue(0);
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE)).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "creating the store's table alters no user table: its columns, indexes and rows are unchanged")
    void openingTheStoreNeverAltersAUserTable(KekropDatabase database) {
        database.execute("CREATE TABLE idem_user_data (id int PRIMARY KEY, note text)");
        database.execute("CREATE INDEX idem_user_data_note ON idem_user_data (note)");
        database.execute("INSERT INTO idem_user_data (id, note) VALUES (?, ?)", 1, "keep me");
        String columnsSql =
                "SELECT column_name || ':' || data_type FROM information_schema.columns "
                        + "WHERE table_name = 'idem_user_data' ORDER BY ordinal_position";
        String indexesSql =
                "SELECT indexdef FROM pg_indexes WHERE tablename = 'idem_user_data' ORDER BY indexname";
        String rowsSql = "SELECT id || '/' || note FROM idem_user_data";
        List<String> columnsBefore = ItSupport.firstColumn(DATABASE.settings(), columnsSql);
        List<String> indexesBefore = ItSupport.firstColumn(DATABASE.settings(), indexesSql);
        List<String> rowsBefore = ItSupport.firstColumn(DATABASE.settings(), rowsSql);

        openStore(null);

        assertThat(ItSupport.firstColumn(DATABASE.settings(), columnsSql)).isEqualTo(columnsBefore);
        assertThat(ItSupport.firstColumn(DATABASE.settings(), indexesSql)).isEqualTo(indexesBefore);
        assertThat(ItSupport.firstColumn(DATABASE.settings(), rowsSql)).isEqualTo(rowsBefore);
        assertThat(ItSupport.tableExists(DATABASE.settings(), "idem_user_data")).isTrue();
    }

    @Test
    @DisplayName(
            "the store uses the default database unless the configuration names another: with a named "
                    + "database the table, the claim and the record all live under that database's own prefix")
    void storeUsesTheDatabaseTheConfigurationNames() {
        try (KekropDatabase other =
                openSecondDatabase("idem-other", "other_", false, SchemaChangesMode.AUTO)) {
            assertThat(other.config().tableNamePrefix()).isEqualTo("other_");
            IdempotentResponse stored =
                    ItSupport.response(201, "{\"id\":7}", "application/json", "/orders/7");

            ItSupport.execute(
                    openStore("idem-other"), ROUTE, "alice", UUID.randomUUID(), KEEP, () -> stored);

            assertThat(ItSupport.tableExists(DATABASE.settings(), "other_idempotency_key"))
                    .isTrue();
            assertThat(ItSupport.count(DATABASE.settings(), "other_idempotency_key")).isEqualTo(1L);
            assertThat(ItSupport.tableExists(DATABASE.settings(), ItSupport.KEY_TABLE))
                    .as("nothing of the store lives under the default database's prefix")
                    .isFalse();
        }
    }

    @Test
    @DisplayName(
            "a schema reconciliation in AUTO mode with schema-drop-orphans = true leaves the table and "
                    + "its records untouched")
    void autoReconciliationWithDroppingOnLeavesTheTableUntouched() {
        assertThat(tableSurvivesReconciliation(true, SchemaChangesMode.AUTO)).isTrue();
    }

    @Test
    @DisplayName(
            "a schema reconciliation in AUTO mode with schema-drop-orphans = false leaves the table and "
                    + "its records untouched")
    void autoReconciliationWithDroppingOffLeavesTheTableUntouched() {
        assertThat(tableSurvivesReconciliation(false, SchemaChangesMode.AUTO)).isTrue();
    }

    @Test
    @DisplayName(
            "a schema reconciliation in STRICT mode neither refuses because of the table nor touches it")
    void strictReconciliationLeavesTheTableUntouched() {
        assertThat(tableSurvivesReconciliation(true, SchemaChangesMode.STRICT)).isTrue();
    }

    /**
     * Stores a record, then opens another database over the same schema and prefix: opening runs a schema
     * reconciliation, which would drop the table were it an orphan. True when the table is still there,
     * holds its record and replays it.
     */
    private boolean tableSurvivesReconciliation(
            boolean dropOrphans, @NotNull SchemaChangesMode mode) {
        UUID key = UUID.randomUUID();
        IdempotentResponse stored =
                ItSupport.response(201, "{\"id\":7}", "application/json", "/orders/7");
        KekropIdempotencyStore store = openStore(null);
        ItSupport.execute(store, ROUTE, "alice", key, KEEP, () -> stored);

        KekropDatabase reconciling =
                openSecondDatabase(
                        "idem-reconcile",
                        KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX,
                        dropOrphans,
                        mode);
        reconciling.close();

        if (!ItSupport.tableExists(DATABASE.settings(), ItSupport.KEY_TABLE)
                || ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE) != 1L) {
            return false;
        }
        return ItSupport.replayOf(stored)
                .equals(
                        ItSupport.execute(
                                store,
                                ROUTE,
                                "alice",
                                key,
                                KEEP,
                                () -> {
                                    throw new AssertionError(
                                            "the record must still be there and be replayed");
                                }));
    }
}
