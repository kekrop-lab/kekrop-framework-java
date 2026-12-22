package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The execute form without a request fingerprint against a live PostgreSQL: the constant marker the record
 * stores, the replay whatever the body is, the replay of a marker record by a call with a fingerprint, the
 * replay of a fingerprinted record by a call without one, and the call that waited for the first
 * transaction.
 */
// Pins WEB-IDEMPOTENCY-FINGERPRINT-8
// Pins WEB-IDEMPOTENCY-FINGERPRINT-9
// Pins WEB-IDEMPOTENCY-FINGERPRINT-10
// Pins WEB-IDEMPOTENCY-FINGERPRINT-11
@Timeout(120)
class IdempotencyNoFingerprintIT {

    @RegisterExtension static final KekropDatabaseExtension DATABASE = ItSupport.extension();

    private static final String ROUTE = "POST /orders/{id}";
    private static final String SCOPE = "alice";
    private static final Duration KEEP = Duration.ofHours(1);
    private static final String TARGET = "/orders/1?dry=false";
    private static final byte[] BODY = "{\"qty\":1}".getBytes(StandardCharsets.UTF_8);
    private static final byte[] OTHER_BODY = "{\"qty\":2}".getBytes(StandardCharsets.UTF_8);
    private static final String MARKER_HEX = "00".repeat(32);

    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final CountDownLatch firstIsInsideTheRoute = new CountDownLatch(1);
    private final CountDownLatch releaseTheFirst = new CountDownLatch(1);

    private KekropIdempotencyStore store;

    @BeforeEach
    void openStoreAndUserTable(KekropDatabase database) {
        database.execute("CREATE TABLE idem_orders (id int)");
        store =
                KekropIdempotencyStore.open(
                        new KekropIdempotencyConfig(
                                null,
                                KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS,
                                KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
    }

    @AfterEach
    void stopThreads() {
        releaseTheFirst.countDown();
        pool.shutdownNow();
    }

    private @NotNull IdempotentResponse callWithoutFingerprint(
            @NotNull UUID key, @NotNull AtomicInteger runs, @NotNull String responseBody) {
        return store.execute(
                ROUTE,
                SCOPE,
                key,
                KEEP,
                () -> {
                    runs.incrementAndGet();
                    return new IdempotentResponse(201, responseBody, Map.of(), false);
                });
    }

    private @NotNull IdempotentResponse callWithFingerprint(
            @NotNull UUID key,
            byte @NotNull [] body,
            @NotNull AtomicInteger runs,
            @NotNull String responseBody) {
        return store.execute(
                ROUTE,
                SCOPE,
                key,
                KEEP,
                TARGET,
                body,
                () -> {
                    runs.incrementAndGet();
                    return new IdempotentResponse(201, responseBody, Map.of(), false);
                });
    }

    /** The stored request fingerprints as lower-case hex, ordered so two reads compare. */
    private static @NotNull List<String> storedFingerprints() {
        return ItSupport.firstColumn(
                DATABASE.settings(),
                "SELECT encode(request_fingerprint, 'hex') FROM "
                        + ItSupport.KEY_TABLE
                        + " ORDER BY 1");
    }

    @Test
    @DisplayName(
            "two calls without a fingerprint on one key replay: the route runs once and the second call "
                    + "gets the first response")
    void secondCallWithoutFingerprintReplays() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        IdempotentResponse first = callWithoutFingerprint(key, runs, "first");

        IdempotentResponse second = callWithoutFingerprint(key, runs, "second");

        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(second.body()).isEqualTo("first");
        assertThat(runs).hasValue(1);
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE)).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "a record stored without a fingerprint holds 32 zero bytes, identical for two keys")
    void recordHoldsTheConstantMarker() {
        AtomicInteger runs = new AtomicInteger();

        callWithoutFingerprint(UUID.randomUUID(), runs, "one");
        callWithoutFingerprint(UUID.randomUUID(), runs, "two");

        assertThat(runs).hasValue(2);
        assertThat(storedFingerprints()).containsExactly(MARKER_HEX, MARKER_HEX);
    }

    @Test
    @DisplayName(
            "a record stored without a fingerprint, then calls with a fingerprint on the same key and "
                    + "different bodies: they replay, the route does not run and the record is unchanged")
    void callWithFingerprintReplaysAMarkerRecord() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        callWithoutFingerprint(key, runs, "marker");
        List<String> before = storedFingerprints();

        IdempotentResponse replay = callWithFingerprint(key, BODY, runs, "fingerprinted");
        IdempotentResponse replayOther =
                callWithFingerprint(key, OTHER_BODY, runs, "fingerprinted other");

        assertThat(replay.replayed()).isTrue();
        assertThat(replay.body()).isEqualTo("marker");
        assertThat(replayOther.replayed()).isTrue();
        assertThat(replayOther.body()).isEqualTo("marker");
        assertThat(runs).hasValue(1);
        assertThat(storedFingerprints()).as("the stored record is unchanged").isEqualTo(before);
    }

    @Test
    @DisplayName(
            "a record stored with a fingerprint, then a call without one: it replays, the route does "
                    + "not run and the record is unchanged")
    void callWithoutFingerprintReplaysAFingerprintedRecord() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        callWithFingerprint(key, BODY, runs, "fingerprinted");
        List<String> before = storedFingerprints();

        IdempotentResponse replay = callWithoutFingerprint(key, runs, "marker");

        assertThat(replay.replayed()).isTrue();
        assertThat(replay.body()).isEqualTo("fingerprinted");
        assertThat(runs).hasValue(1);
        assertThat(storedFingerprints())
                .as("the stored record is unchanged")
                .isEqualTo(before)
                .doesNotContain(MARKER_HEX);
    }

    @Test
    @DisplayName(
            "a call with a fingerprint is still refused when the record holds another real fingerprint")
    void callWithFingerprintStillRefusesARealFingerprintMismatch() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        callWithFingerprint(key, BODY, runs, "first");

        assertThatThrownBy(() -> callWithFingerprint(key, OTHER_BODY, runs, "other"))
                .isInstanceOf(KekropIdempotencyKeyReusedException.class);

        assertThat(runs).hasValue(1);
    }

    @Test
    @DisplayName(
            "a call without a fingerprint that waited for a first one without a fingerprint replays "
                    + "once the first commits, without running the route")
    void waitingCallWithoutFingerprintReplaysAMarkerRecord() throws Exception {
        UUID key = UUID.randomUUID();
        Future<IdempotentResponse> first =
                pool.submit(() ->
                        store.execute(
                                ROUTE,
                                SCOPE,
                                key,
                                KEEP,
                                () -> {
                                    firstIsInsideTheRoute.countDown();
                                    awaitQuietly(releaseTheFirst);
                                    return new IdempotentResponse(201, "first", Map.of(), false);
                                }));
        assertThat(firstIsInsideTheRoute.await(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .as("the first call is in its route")
                .isTrue();
        AtomicInteger secondRuns = new AtomicInteger();
        Future<IdempotentResponse> second =
                pool.submit(() -> callWithoutFingerprint(key, secondRuns, "second"));
        awaitABackendWaitingOnALock(second);
        assertThat(second.isDone())
                .as("the second call waits while the first transaction is open")
                .isFalse();

        releaseTheFirst.countDown();

        assertThat(first.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS).replayed()).isFalse();
        IdempotentResponse replay = second.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.body()).isEqualTo("first");
        assertThat(secondRuns).hasValue(0);
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE)).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "a call without a fingerprint that waited for a fingerprinted first call replays once the "
                    + "first commits")
    void waitingCallWithoutFingerprintReplaysAFingerprintedRecord() throws Exception {
        UUID key = UUID.randomUUID();
        Future<IdempotentResponse> first =
                pool.submit(() ->
                        store.execute(
                                ROUTE,
                                SCOPE,
                                key,
                                KEEP,
                                TARGET,
                                BODY,
                                () -> {
                                    firstIsInsideTheRoute.countDown();
                                    awaitQuietly(releaseTheFirst);
                                    return new IdempotentResponse(201, "first", Map.of(), false);
                                }));
        assertThat(firstIsInsideTheRoute.await(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .isTrue();
        AtomicInteger secondRuns = new AtomicInteger();
        Future<IdempotentResponse> second =
                pool.submit(() -> callWithoutFingerprint(key, secondRuns, "second"));
        awaitABackendWaitingOnALock(second);

        releaseTheFirst.countDown();

        assertThat(first.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS).body())
                .isEqualTo("first");
        IdempotentResponse replay = second.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.body()).isEqualTo("first");
        assertThat(secondRuns).hasValue(0);
    }

    private static void awaitQuietly(@NotNull CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new AssertionError("the first call was never released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while holding the first transaction open", e);
        }
    }

    /** Polls until some backend of this database waits on a lock, which is where a blocked claim waits. */
    private static void awaitABackendWaitingOnALock(@NotNull Future<?> blockedCall)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(ItSupport.PATIENCE_SECONDS);
        while (System.nanoTime() < deadline) {
            long waiting =
                    ItSupport.firstColumn(
                                    DATABASE.settings(),
                                    "SELECT count(*) FROM pg_stat_activity "
                                            + "WHERE wait_event_type = 'Lock' AND datname = current_database()")
                            .stream()
                            .mapToLong(Long::parseLong)
                            .sum();
            if (waiting > 0) {
                return;
            }
            if (finishedWithinPollInterval(blockedCall)) {
                ItSupport.failBlockedCallFinished(blockedCall);
            }
        }
        fail("No backend waited on a lock: the second call did not wait on the unique index.");
    }

    private static boolean finishedWithinPollInterval(@NotNull Future<?> call)
            throws InterruptedException {
        try {
            call.get(25, TimeUnit.MILLISECONDS);
            return true;
        } catch (ExecutionException e) {
            return true;
        } catch (TimeoutException e) {
            return false;
        }
    }
}
