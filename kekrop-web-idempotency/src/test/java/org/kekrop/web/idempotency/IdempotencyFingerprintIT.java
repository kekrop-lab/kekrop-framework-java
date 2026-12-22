package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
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
 * The request fingerprint against a live PostgreSQL: the digest the record stores, the refusal of a
 * committed, unexpired record with another fingerprint (the route not run, the record unchanged), the
 * replay of the same fingerprint, and the comparison of a call that waited for the first transaction.
 */
// Pins WEB-IDEMPOTENCY-FINGERPRINT-1
// Pins WEB-IDEMPOTENCY-FINGERPRINT-2
// Pins WEB-IDEMPOTENCY-FINGERPRINT-3
// Pins WEB-IDEMPOTENCY-FINGERPRINT-4
// Pins WEB-IDEMPOTENCY-FINGERPRINT-5
// Pins WEB-IDEMPOTENCY-FINGERPRINT-6
// Pins WEB-IDEMPOTENCY-WAIT-2
@Timeout(120)
class IdempotencyFingerprintIT {

    @RegisterExtension static final KekropDatabaseExtension DATABASE = ItSupport.extension();

    private static final String ROUTE = "POST /orders/{id}";
    private static final String SCOPE = "alice";
    private static final Duration KEEP = Duration.ofHours(1);
    private static final String TARGET = "/orders/1?dry=false";
    private static final byte[] BODY = "{\"qty\":1}".getBytes(StandardCharsets.UTF_8);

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

    private @NotNull IdempotentResponse call(
            @NotNull UUID key,
            @NotNull String target,
            byte @NotNull [] body,
            @NotNull AtomicInteger runs,
            @NotNull String responseBody) {
        return store.execute(
                ROUTE,
                SCOPE,
                key,
                KEEP,
                target,
                body,
                () -> {
                    runs.incrementAndGet();
                    return new IdempotentResponse(201, responseBody, Map.of(), false);
                });
    }

    private static byte @NotNull [] fingerprintOf(@NotNull String target, byte @NotNull [] body) {
        byte[] targetBytes = target.getBytes(StandardCharsets.UTF_8);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(ByteBuffer.allocate(Long.BYTES).putLong(targetBytes.length).array());
            digest.update(targetBytes);
            digest.update(body);
            return digest.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    /** The key table's rows as text, which shows every stored value, ordered so two reads compare. */
    private static @NotNull List<String> rowTexts() {
        return ItSupport.firstColumn(
                DATABASE.settings(),
                "SELECT t::text FROM " + ItSupport.KEY_TABLE + " t ORDER BY 1");
    }

    @Test
    @DisplayName(
            "the record stores the SHA-256 of the 8-byte big-endian target length, the UTF-8 target and "
                    + "the body, and neither the target nor the body")
    void recordStoresTheDocumentedDigestOnly() {
        AtomicInteger runs = new AtomicInteger();

        call(UUID.randomUUID(), TARGET, BODY, runs, "ok");

        String expected = HexFormat.of().formatHex(fingerprintOf(TARGET, BODY));
        assertThat(rowTexts())
                .hasSize(1)
                .allSatisfy(row ->
                        assertThat(row.toLowerCase())
                                .contains(expected)
                                .doesNotContain("dry=false")
                                .doesNotContain("qty"));
    }

    @Test
    @DisplayName("the target is digested as received and a non-ASCII target uses its UTF-8 length")
    void nonAsciiTargetIsDigestedByItsUtf8Bytes() {
        String target = "/orders/éè?q=%C3%A9";
        AtomicInteger runs = new AtomicInteger();

        call(UUID.randomUUID(), target, new byte[0], runs, "ok");

        String expected = HexFormat.of().formatHex(fingerprintOf(target, new byte[0]));
        assertThat(rowTexts())
                .hasSize(1)
                .allSatisfy(row -> assertThat(row.toLowerCase()).contains(expected));
    }

    @Test
    @DisplayName(
            "the same key with the same target and body replays the stored response and does not run the "
                    + "route")
    void sameTargetAndBodyReplays() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        IdempotentResponse first = call(key, TARGET, BODY, runs, "first");

        IdempotentResponse second = call(key, TARGET, BODY.clone(), runs, "second");

        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(second.body()).isEqualTo("first");
        assertThat(runs).hasValue(1);
    }

    @Test
    @DisplayName(
            "the same key with a different body is refused with KekropIdempotencyKeyReusedException: the "
                    + "route does not run and the record is unchanged")
    void differentBodyIsRefusedAndRecordUnchanged() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        call(key, TARGET, BODY, runs, "first");
        List<String> before = rowTexts();

        assertThatThrownBy(() ->
                        call(
                                key,
                                TARGET,
                                "{\"qty\":2}".getBytes(StandardCharsets.UTF_8),
                                runs,
                                "other"))
                .isInstanceOf(KekropIdempotencyKeyReusedException.class);

        assertThat(runs).as("the refused call did not run the route").hasValue(1);
        assertThat(rowTexts()).as("the stored record is unchanged").isEqualTo(before);
        assertThat(call(key, TARGET, BODY, runs, "again").body())
                .as("the original request still replays")
                .isEqualTo("first");
    }

    @Test
    @DisplayName(
            "the same key under the same route template but another concrete path is refused: "
                    + "POST /orders/1 and POST /orders/2 never replay each other")
    void differentConcretePathIsRefused() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        call(key, "/orders/1", BODY, runs, "order 1");

        assertThatThrownBy(() -> call(key, "/orders/2", BODY, runs, "order 2"))
                .isInstanceOf(KekropIdempotencyKeyReusedException.class);

        assertThat(runs).hasValue(1);
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE)).isEqualTo(1L);
    }

    @Test
    @DisplayName("a different query string alone makes the request different")
    void differentQueryStringIsRefused() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        call(key, "/orders/1?dry=false", BODY, runs, "real");

        assertThatThrownBy(() -> call(key, "/orders/1?dry=true", BODY, runs, "dry"))
                .isInstanceOf(KekropIdempotencyKeyReusedException.class);

        assertThat(runs).hasValue(1);
    }

    @Test
    @DisplayName("a body present against an earlier empty body is a different request")
    void emptyBodyAndNonEmptyBodyDiffer() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        call(key, TARGET, new byte[0], runs, "no body");

        assertThatThrownBy(() -> call(key, TARGET, BODY, runs, "with body"))
                .isInstanceOf(KekropIdempotencyKeyReusedException.class);

        assertThat(call(key, TARGET, new byte[0], runs, "again").body()).isEqualTo("no body");
    }

    @Test
    @DisplayName(
            "moving a byte from the target to the body is a different request: the length prefix keeps "
                    + "the digested bytes unambiguous")
    void shiftingABetweenTargetAndBodyIsADifferentRequest() {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        call(key, "/a", "bc".getBytes(StandardCharsets.UTF_8), runs, "first");

        assertThatThrownBy(() ->
                        call(key, "/ab", "c".getBytes(StandardCharsets.UTF_8), runs, "second"))
                .isInstanceOf(KekropIdempotencyKeyReusedException.class);

        assertThat(runs).hasValue(1);
    }

    @Test
    @DisplayName(
            "an expired record with another fingerprint is not refused: it counts as absent, the route "
                    + "runs and the new fingerprint is stored")
    void expiredRecordWithAnotherFingerprintIsReplaced() throws InterruptedException {
        UUID key = UUID.randomUUID();
        AtomicInteger runs = new AtomicInteger();
        store.execute(
                ROUTE,
                SCOPE,
                key,
                Duration.ofMillis(200),
                TARGET,
                BODY,
                () -> {
                    runs.incrementAndGet();
                    return new IdempotentResponse(200, "old", Map.of(), false);
                });
        Thread.sleep(600);

        IdempotentResponse fresh = call(key, "/orders/2", BODY, runs, "new");

        assertThat(fresh.replayed()).isFalse();
        assertThat(fresh.body()).isEqualTo("new");
        assertThat(runs).hasValue(2);
        assertThat(rowTexts())
                .hasSize(1)
                .allSatisfy(row ->
                        assertThat(row.toLowerCase())
                                .contains(
                                        HexFormat.of()
                                                .formatHex(fingerprintOf("/orders/2", BODY))));
    }

    @Test
    @DisplayName(
            "KekropIdempotencyKeyReusedException answers 422 with the code IDEMPOTENCY_KEY_REUSED")
    void keyReusedExceptionCarriesStatus422AndTheDocumentedCode() {
        var problem = new KekropIdempotencyKeyReusedException("refused").problem();

        assertThat(problem.status()).isEqualTo(422);
        assertThat(problem.code()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    @DisplayName(
            "a concurrent call with a different body that waited for the first is refused with "
                    + "KekropIdempotencyKeyReusedException once the first commits, without running the route")
    void waitingCallWithADifferentBodyIsRefusedAfterTheFirstCommits() throws Exception {
        UUID key = UUID.randomUUID();
        AtomicInteger firstRuns = new AtomicInteger();
        AtomicInteger secondRuns = new AtomicInteger();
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
                                    firstRuns.incrementAndGet();
                                    firstIsInsideTheRoute.countDown();
                                    awaitQuietly(releaseTheFirst);
                                    return new IdempotentResponse(201, "first", Map.of(), false);
                                }));
        assertThat(firstIsInsideTheRoute.await(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .as("the first call is in its route")
                .isTrue();
        Future<IdempotentResponse> second =
                pool.submit(() ->
                        call(
                                key,
                                TARGET,
                                "{\"qty\":2}".getBytes(StandardCharsets.UTF_8),
                                secondRuns,
                                "second"));
        awaitABackendWaitingOnALock(second);
        assertThat(second.isDone())
                .as("the second call waits while the first transaction is open")
                .isFalse();

        releaseTheFirst.countDown();

        assertThat(first.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS).body())
                .isEqualTo("first");
        assertThatThrownBy(() -> second.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(KekropIdempotencyKeyReusedException.class);
        assertThat(secondRuns).as("the refused call never ran the route").hasValue(0);
        assertThat(firstRuns).hasValue(1);
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE)).isEqualTo(1L);
        assertThat(call(key, TARGET, BODY, secondRuns, "third").body())
                .as("the first call's record is intact")
                .isEqualTo("first");
    }

    @Test
    @DisplayName(
            "a concurrent call with another concrete path that waited for the first is refused once the "
                    + "first commits")
    void waitingCallWithAnotherPathIsRefusedAfterTheFirstCommits() throws Exception {
        UUID key = UUID.randomUUID();
        AtomicInteger secondRuns = new AtomicInteger();
        Future<IdempotentResponse> first =
                pool.submit(() ->
                        store.execute(
                                ROUTE,
                                SCOPE,
                                key,
                                KEEP,
                                "/orders/1",
                                BODY,
                                () -> {
                                    firstIsInsideTheRoute.countDown();
                                    awaitQuietly(releaseTheFirst);
                                    return new IdempotentResponse(201, "first", Map.of(), false);
                                }));
        assertThat(firstIsInsideTheRoute.await(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .isTrue();
        Future<IdempotentResponse> second =
                pool.submit(() -> call(key, "/orders/2", BODY, secondRuns, "second"));
        awaitABackendWaitingOnALock(second);

        releaseTheFirst.countDown();

        assertThat(first.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS).body())
                .isEqualTo("first");
        assertThatThrownBy(() -> second.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(KekropIdempotencyKeyReusedException.class);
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

    /**
     * Waits up to one poll interval for {@code call} to finish and reports whether it did: the wait ends as
     * soon as the call completes. A failure of the call is not raised here; the test's own {@code get} on
     * the future surfaces it.
     */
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
