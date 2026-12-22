package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.testkit.KekropDatabaseExtension;

/**
 * The cleanup against a claim that is replacing the very same expired row. The claim transaction is held
 * open on the expired row (it has rewritten it with a new keep-until but not committed) while the cleanup
 * runs; then the claim commits. Under READ COMMITTED a delete that had chosen the row as expired and then
 * waited for the claim must not remove the row the claim has just made live. The test does not need the
 * cleanup to wait: it passes whether the cleanup skips the locked row or waits and re-checks, and fails if
 * a live row can be deleted.
 */
// Pins WEB-IDEMPOTENCY-CLEANUP-1
@Timeout(120)
class IdempotencyCleanupRaceIT {

    @RegisterExtension static final KekropDatabaseExtension DATABASE = ItSupport.extension();

    private static final String ROUTE = "POST /orders";
    private static final String SCOPE = "alice";

    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final CountDownLatch claimIsInsideTheRoute = new CountDownLatch(1);
    private final CountDownLatch releaseTheClaim = new CountDownLatch(1);

    @AfterEach
    void stopThreads() {
        releaseTheClaim.countDown();
        pool.shutdownNow();
    }

    private static void awaitQuietly(@NotNull CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new AssertionError("the claim was never released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while holding the claim open", e);
        }
    }

    /** Polls until the future is done or some backend of this database waits on a lock. */
    private static void awaitDoneOrLockWait(@NotNull Future<?> future) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(ItSupport.PATIENCE_SECONDS);
        while (System.nanoTime() < deadline && !future.isDone()) {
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
            if (finishedWithinPollInterval(future)) {
                return;
            }
        }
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
            "a claim that replaces an expired row while the cleanup runs is never undone by the cleanup: "
                    + "the live row survives and is replayed")
    void liveRowSurvivesACleanupThatRacesItsClaim() throws Exception {
        KekropIdempotencyStore store =
                KekropIdempotencyStore.open(
                        new KekropIdempotencyConfig(
                                null,
                                KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS,
                                KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES));
        UUID key = UUID.randomUUID();
        ItSupport.execute(
                store,
                ROUTE,
                SCOPE,
                key,
                Duration.ofMillis(100),
                () -> ItSupport.response(200, "old", null, null));
        Thread.sleep(400);
        IdempotentResponse live = ItSupport.response(201, "new", null, null);
        Future<IdempotentResponse> claim =
                pool.submit(() ->
                        ItSupport.execute(
                                store,
                                ROUTE,
                                SCOPE,
                                key,
                                Duration.ofHours(1),
                                () -> {
                                    claimIsInsideTheRoute.countDown();
                                    awaitQuietly(releaseTheClaim);
                                    return live;
                                }));
        assertThat(claimIsInsideTheRoute.await(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS))
                .as("the claim reached its route")
                .isTrue();

        Future<Integer> cleanup = pool.submit(() -> store.deleteExpired(10));
        awaitDoneOrLockWait(cleanup);
        releaseTheClaim.countDown();

        assertThat(claim.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS)).isEqualTo(live);
        cleanup.get(ItSupport.PATIENCE_SECONDS, TimeUnit.SECONDS);
        assertThat(ItSupport.count(DATABASE.settings(), ItSupport.KEY_TABLE))
                .as("the row the claim made live is still there")
                .isEqualTo(1L);
        assertThat(
                        ItSupport.execute(
                                store,
                                ROUTE,
                                SCOPE,
                                key,
                                Duration.ofHours(1),
                                () -> {
                                    throw new AssertionError(
                                            "the live record must be replayed, not run again");
                                }))
                .isEqualTo(ItSupport.replayOf(live));
    }
}
