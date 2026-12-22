package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.SchemaChangesMode;
import org.kekrop.database.testkit.ConnectionSettings;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * Refusals and housekeeping of the store against a live PostgreSQL: a table name that is not a safe
 * identifier, a keep that cannot be represented, the {@code keep_until} index and the batched cleanup.
 */
// Pins WEB-IDEMPOTENCY-TABLE-1
// Pins WEB-IDEMPOTENCY-EXECUTE-8
// Pins WEB-IDEMPOTENCY-CLEANUP-1
class IdempotencyHardeningIT {

    @RegisterExtension static final KekropDatabaseExtension DATABASE = ItSupport.extension();

    private static final String ROUTE = "POST /orders";
    private static final Duration KEEP = Duration.ofHours(1);
    private static final Duration SHORT = Duration.ofMillis(100);

    private KekropIdempotencyStore store;

    @BeforeEach
    void openStore() {
        store =
                KekropIdempotencyStore.open(
                        new KekropIdempotencyConfig(
                                null,
                                KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS,
                                KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
    }

    private static @NotNull KekropDatabase openWithPrefix(
            @NotNull String name, @NotNull String prefix) {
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
                        false,
                        SchemaChangesMode.AUTO));
    }

    private static void assertRefusedAsUnsafeName(@NotNull String name, @NotNull String prefix) {
        try (KekropDatabase other = openWithPrefix(name, prefix)) {
            assertThat(other.config().tableNamePrefix()).isEqualTo(prefix);
            assertThatThrownBy(() ->
                            KekropIdempotencyStore.open(
                                    new KekropIdempotencyConfig(
                                            name,
                                            KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS,
                                            KekropIdempotencyConfig
                                                    .DEFAULT_CLEANUP_INTERVAL_MINUTES)))
                    .as("prefix '%s'", prefix)
                    .isInstanceOf(KekropIdempotencyException.class)
                    .hasMessageContaining("table-name-prefix")
                    .hasMessageContaining("safe PostgreSQL identifier");
        }
    }

    @Test
    @DisplayName(
            "a table-name prefix with a semicolon, a quote, a hyphen or a space is refused before any SQL "
                    + "is built from it")
    void unsafePrefixIsRefused() {
        assertRefusedAsUnsafeName("idem-bad-1", "x; DROP TABLE kekrop_idempotency_key; --");
        assertRefusedAsUnsafeName("idem-bad-2", "x\"y_");
        assertRefusedAsUnsafeName("idem-bad-3", "my-app_");
        assertRefusedAsUnsafeName("idem-bad-4", "my app_");
    }

    @Test
    @DisplayName("a prefix that makes the name longer than 63 characters is refused")
    void tooLongNameIsRefused() {
        assertRefusedAsUnsafeName("idem-bad-5", "p".repeat(60) + "_");
    }

    @Test
    @DisplayName(
            "a keep whose milliseconds overflow, or that is too long for a timestamptz, is refused with "
                    + "KekropIdempotencyException before a transaction opens: no ArithmeticException, no row, no route run")
    void unrepresentableKeepIsRefused() {
        AtomicInteger runs = new AtomicInteger();
        for (Duration keep :
                List.of(
                        Duration.ofSeconds(Long.MAX_VALUE),
                        Duration.ofDays(400_000_000L),
                        Duration.ofDays(110_000_000L))) {
            assertThatThrownBy(() ->
                            ItSupport.execute(
                                    store,
                                    ROUTE,
                                    "alice",
                                    UUID.randomUUID(),
                                    keep,
                                    () -> {
                                        runs.incrementAndGet();
                                        return ItSupport.response(201, "ok", null, null);
                                    }))
                    .as("keep %s", keep)
                    .isInstanceOf(KekropIdempotencyException.class);
        }

        assertThat(runs).hasValue(0);
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE)).isZero();
    }

    @Test
    @DisplayName("a long but representable keep, five years, is accepted and replayed")
    void aKeepOfYearsIsAccepted() {
        UUID key = UUID.randomUUID();
        IdempotentResponse stored = ItSupport.response(201, "ok", null, null);
        ItSupport.execute(store, ROUTE, "alice", key, Duration.ofDays(5 * 365L), () -> stored);

        IdempotentResponse replay =
                ItSupport.execute(
                        store,
                        ROUTE,
                        "alice",
                        key,
                        KEEP,
                        () -> {
                            throw new AssertionError("the record must be replayed");
                        });

        assertThat(replay).isEqualTo(ItSupport.replayOf(stored));
    }

    @Test
    @DisplayName("the table has an index on keep_until beside the unique one")
    void keepUntilIsIndexed() {
        List<String> indexes =
                ItSupport.firstColumn(
                        DATABASE.settings(),
                        "SELECT indexdef FROM pg_indexes WHERE schemaname = 'public' AND tablename = '"
                                + ItSupport.KEY_TABLE
                                + "'");

        assertThat(indexes)
                .anySatisfy(definition ->
                        assertThat(definition)
                                .doesNotContainIgnoringCase("UNIQUE")
                                .contains("(keep_until)"));
    }

    @Test
    @DisplayName(
            "opening the store a second time neither fails on the existing index nor adds a second one")
    void reopeningKeepsOneKeepUntilIndex() {
        KekropIdempotencyStore.open(
                new KekropIdempotencyConfig(
                        null,
                        KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS,
                        KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));

        List<String> indexes =
                ItSupport.firstColumn(
                        DATABASE.settings(),
                        "SELECT indexdef FROM pg_indexes WHERE schemaname = 'public' AND tablename = '"
                                + ItSupport.KEY_TABLE
                                + "' AND indexdef LIKE '%(keep_until)'");

        assertThat(indexes).hasSize(1);
    }

    @Test
    @DisplayName(
            "the cleanup deletes in batches until none is full: with a batch of 2, five expired rows all "
                    + "go and the unexpired one stays")
    void cleanupDeletesInBatches() throws InterruptedException {
        for (int i = 0; i < 5; i++) {
            ItSupport.execute(
                    store,
                    ROUTE,
                    "user" + i,
                    UUID.randomUUID(),
                    SHORT,
                    () -> ItSupport.response(201, "x", null, null));
        }
        ItSupport.execute(
                store,
                ROUTE,
                "live",
                UUID.randomUUID(),
                KEEP,
                () -> ItSupport.response(201, "live", null, null));
        Thread.sleep(400);

        int deleted = store.deleteExpired(2);

        assertThat(deleted).isEqualTo(5);
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE)).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "a batch that is exactly full is followed by one more, which finds nothing: four expired rows "
                    + "with a batch of 2")
    void exactlyFullBatchesTerminate() throws InterruptedException {
        for (int i = 0; i < 4; i++) {
            ItSupport.execute(
                    store,
                    ROUTE,
                    "user" + i,
                    UUID.randomUUID(),
                    SHORT,
                    () -> ItSupport.response(201, "x", null, null));
        }
        Thread.sleep(400);

        assertThat(store.deleteExpired(2)).isEqualTo(4);
        assertThat(store.deleteExpired(2)).isZero();
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE)).isZero();
    }
}
