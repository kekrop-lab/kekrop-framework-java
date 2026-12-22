package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import java.time.Duration;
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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * Two calls with one (route, scope, key) at once, against a live PostgreSQL. The first call holds its
 * transaction open inside the route; the second one has to wait on the unique index until the first ends,
 * and only the database does the waiting. Each test proves the second call is really waiting (a backend
 * waits on a lock) before it lets the first one go, so no result below can come from the second call
 * simply running late.
 */
// Pins WEB-IDEMPOTENCY-WAIT-1
// Pins WEB-IDEMPOTENCY-WAIT-2
// Pins WEB-IDEMPOTENCY-WAIT-3
@Timeout(120)
class IdempotencyWaitIT {

    @RegisterExtension static final KekropDatabaseExtension DATABASE = ItSupport.extension();

    private static final String ROUTE = "POST /orders";
    private static final String SCOPE = "alice";
    private static final Duration KEEP = Duration.ofHours(1);

    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final CountDownLatch firstIsInsideTheRoute = new CountDownLatch(1);
    private final CountDownLatch releaseTheFirst = new CountDownLatch(1);
    private final AtomicInteger firstRuns = new AtomicInteger();
    private final AtomicInteger secondRuns = new AtomicInteger();

    @BeforeEach
    void prepare(KekropDatabase database) {
        database.execute("CREATE TABLE idem_orders (id int)");
    }

    @AfterEach
    void stopThreads() {
        releaseTheFirst.countDown();
        pool.shutdownNow();
    }

    private static @NotNull KekropIdempotencyStore openStore(int waitTimeoutSeconds) {
        return KekropIdempotencyStore.open(
                new KekropIdempotencyConfig(
                        null,
                        waitTimeoutSeconds,
                        KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
    }

    /** Starts a call whose route announces itself and then keeps its transaction open until released. */
    private @NotNull Future<IdempotentResponse> startFirstCallHeldOpen(
            @NotNull KekropIdempotencyStore store,
            @NotNull UUID key,
            @NotNull IdempotentResponse response,
            @Nullable RuntimeException failAfterRelease)
            throws InterruptedException {
        Future<IdempotentResponse> first =
                pool.submit(() ->
                        ItSupport.execute(
                                store,
                                ROUTE,
                                SCOPE,
                                key,
                                KEEP,
                                () -> {
                                    firstRuns.incrementAndGet();
                                    firstIsInsideTheRoute.countDown();
                                    awaitQuietly(releaseTheFirst);
                                    if (failAfterRelease != null) {
                                        throw failAfterRelease;
                                    }
                                    return response;
                                }));
        assertThat(firstIsInsideTheRoute.await(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .as("the first call reached its route")
                .isTrue();
        return first;
    }

    private @NotNull Future<IdempotentResponse> startSecondCall(
            @NotNull KekropIdempotencyStore store,
            @NotNull UUID key,
            @NotNull IdempotentResponse response) {
        return pool.submit(() ->
                ItSupport.execute(
                        store,
                        ROUTE,
                        SCOPE,
                        key,
                        KEEP,
                        () -> {
                            secondRuns.incrementAndGet();
                            return response;
                        }));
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
     * Waits up to one poll interval for {@code future} to finish and reports whether it did: the wait ends
     * as soon as the work completes, so the poll loop stops waiting for a lock that will never come. A
     * failure of the work is not raised here; the test's own {@code get} on the future surfaces it.
     */
    private static boolean finishedWithinPollInterval(@NotNull Future<?> future)
            throws InterruptedException {
        try {
            future.get(25, TimeUnit.MILLISECONDS);
            return true;
        } catch (ExecutionException e) {
            return true;
        } catch (TimeoutException e) {
            return false;
        }
    }

    @Test
    @DisplayName(
            "two concurrent calls with one key run the route exactly once and both return the same "
                    + "response: the second waits for the first to commit, then replays")
    void secondCallWaitsForTheFirstCommitThenReplaysItsResponse() throws Exception {
        KekropIdempotencyStore store = openStore(30);
        UUID key = UUID.randomUUID();
        IdempotentResponse response =
                ItSupport.response(201, "{\"id\":7}", "application/json", "/orders/7");
        Future<IdempotentResponse> first = startFirstCallHeldOpen(store, key, response, null);

        Future<IdempotentResponse> second =
                startSecondCall(
                        store,
                        key,
                        ItSupport.response(201, "{\"id\":8}", "application/json", "/orders/8"));
        awaitABackendWaitingOnALock(second);
        assertThat(second.isDone())
                .as("the second call waits while the first transaction is open")
                .isFalse();
        releaseTheFirst.countDown();

        assertThat(first.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS)).isEqualTo(response);
        assertThat(second.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .isEqualTo(ItSupport.replayOf(response));
        assertThat(firstRuns).hasValue(1);
        assertThat(secondRuns).as("the second call replayed and never ran the route").hasValue(0);
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE)).isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "when the first call rolls back, the waiting call claims the key and runs the route itself")
    void secondCallRunsTheRouteItselfWhenTheFirstRollsBack() throws Exception {
        KekropIdempotencyStore store = openStore(30);
        UUID key = UUID.randomUUID();
        IllegalStateException failure = new IllegalStateException("first route failed");
        Future<IdempotentResponse> first =
                startFirstCallHeldOpen(
                        store, key, ItSupport.response(201, "unused", null, null), failure);
        IdempotentResponse secondResponse =
                ItSupport.response(201, "{\"id\":8}", "application/json", null);

        Future<IdempotentResponse> second = startSecondCall(store, key, secondResponse);
        awaitABackendWaitingOnALock(second);
        releaseTheFirst.countDown();

        assertThatThrownBy(() -> first.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCause(failure);
        assertThat(second.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .isEqualTo(secondResponse);
        assertThat(secondRuns).as("the second call ran the route").hasValue(1);
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE))
                .as("only the second call's record exists")
                .isEqualTo(1L);
    }

    @Test
    @DisplayName(
            "with the first call held past the timeout, the second is refused with 409 and the code "
                    + "IDEMPOTENCY_KEY_IN_PROGRESS, its route does not run, and the first call is undisturbed")
    void secondCallIsRefusedWith409WhenTheFirstOutlastsTheTimeout() throws Exception {
        KekropIdempotencyStore store = openStore(1);
        UUID key = UUID.randomUUID();
        IdempotentResponse response =
                ItSupport.response(201, "{\"id\":7}", "application/json", "/orders/7");
        Future<IdempotentResponse> first = startFirstCallHeldOpen(store, key, response, null);
        long started = System.nanoTime();

        Future<IdempotentResponse> second =
                startSecondCall(store, key, ItSupport.response(201, "{\"id\":8}", null, null));

        assertThatThrownBy(() -> second.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOfSatisfying(
                        KekropIdempotencyInProgressException.class,
                        refusal -> {
                            assertThat(refusal.problem().status()).isEqualTo(409);
                            assertThat(refusal.problem().code())
                                    .isEqualTo("IDEMPOTENCY_KEY_IN_PROGRESS");
                        });
        Duration waited = Duration.ofNanos(System.nanoTime() - started);
        assertThat(waited)
                .as("the second call waited for the configured 1 s before refusing")
                .isGreaterThanOrEqualTo(Duration.ofMillis(800))
                .isLessThan(Duration.ofSeconds(15));
        assertThat(secondRuns).as("the refused call never ran the route").hasValue(0);

        releaseTheFirst.countDown();

        assertThat(first.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .as("the first transaction was not disturbed")
                .isEqualTo(response);
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE))
                .as("nothing was stored for the refused call")
                .isEqualTo(1L);
        assertThat(
                        ItSupport.execute(
                                store,
                                ROUTE,
                                SCOPE,
                                key,
                                KEEP,
                                () -> {
                                    throw new AssertionError(
                                            "the first call's committed record must be replayed");
                                }))
                .isEqualTo(ItSupport.replayOf(response));
    }
}
