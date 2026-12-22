package org.kekrop.database.core.connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.metrics.KekropMetrics;

// Pins DATABASE-CORE-METRICS-2.
/**
 * Bucket-A contract oracle for {@link ConnectionPool}'s metrics:
 * the active/idle/pending/max gauges follow borrow/return, and a timed-out borrow increments the
 * borrow-timeout counter and still records the borrow-wait timer. Each test uses its own unique {@code
 * poolName} (own per-pool tagging) so its gauge series never collides with another test's —
 * the same precedent {@code KekropMetricsTest} uses for a throwaway probe name. Runs against {@link
 * FakeConnection} through the package-private {@link ConnectionFactory} test seam — no real JDBC driver,
 * and reads metrics back only through {@link KekropMetrics#scrape} — never a Micrometer type.
 */
@DisplayName("ConnectionPool metrics")
class ConnectionPoolMetricsTest {

    private static @NotNull ConnectionPool poolOf(
            int size, long borrowTimeoutSeconds, @NotNull String poolName) {
        ConnectionFactory factory = () -> FakeConnection.create(new FakeConnection.State());
        return new ConnectionPool(factory, size, borrowTimeoutSeconds, TimeUnit.SECONDS, poolName);
    }

    @Test
    @DisplayName("active/idle gauges follow borrow and return; max reports the configured size")
    void activeAndIdleGaugesFollowBorrowAndReturn() throws SQLException {
        String poolName = "metrics-test-" + System.nanoTime();
        ConnectionPool pool = poolOf(2, 1, poolName);

        assertGauge(poolName, "active", 0.0);
        assertGauge(poolName, "idle", 0.0);
        assertGauge(poolName, "max", 2.0);

        Connection first = pool.getConnection();
        assertGauge(poolName, "active", 1.0);
        assertGauge(poolName, "idle", 0.0);

        Connection second = pool.getConnection();
        assertGauge(poolName, "active", 2.0);

        first.close();
        assertGauge(poolName, "active", 1.0);
        assertGauge(poolName, "idle", 1.0);

        second.close();
        assertGauge(poolName, "active", 0.0);
        assertGauge(poolName, "idle", 2.0);
    }

    /**
     * The {@code pending} gauge is the one required gauge
     * own Oracle names that the original test suite never asserted. A borrower that finds an idle
     * connection or spare capacity never contends on anything (the two fast paths {@code
     * ConnectionPool.borrow} tries first), so exercising this gauge genuinely needs a SECOND thread
     * actually blocked in the pool's own wait — exhausting the pool on the main thread first, then
     * spin-asserting the gauge reads {@code 1.0} while that second thread is provably still running (a
     * {@link CountDownLatch} only proves the thread STARTED, never that it reached the blocking {@code
     * idle.poll(...)} call — the spin-assert against the scrape text is what actually observes that),
     * and back to {@code 0.0} once the blocked borrow completes.
     */
    @Test
    @DisplayName(
            "pending gauge reads 1 while a second borrower is genuinely blocked waiting for a "
                    + "connection, and returns to 0 once that borrow completes")
    void pendingGaugeReflectsAGenuinelyBlockedBorrowerThenReturnsToZero() throws Exception {
        String poolName = "metrics-test-" + System.nanoTime();
        // A generous borrow timeout (well above the spin-assert budget below) so the second thread
        // is
        // still genuinely BLOCKED — not already given up — when this test releases the first
        // connection.
        ConnectionPool pool = poolOf(1, 10, poolName);
        Connection first = pool.getConnection();
        assertGauge(poolName, "pending", 0.0);

        CountDownLatch threadStarted = new CountDownLatch(1);
        AtomicReference<Connection> blockedResult = new AtomicReference<>();
        AtomicReference<SQLException> blockedFailure = new AtomicReference<>();
        Thread blockedBorrower =
                new Thread(() -> {
                    threadStarted.countDown();
                    try {
                        blockedResult.set(pool.getConnection());
                    } catch (SQLException e) {
                        blockedFailure.set(e);
                    }
                });
        blockedBorrower.start();
        assertThat(threadStarted.await(2, TimeUnit.SECONDS))
                .as("the second thread started running")
                .isTrue();

        awaitGaugeValue(poolName, "pending", 1.0, Duration.ofSeconds(2));

        // Releasing the only connection unblocks the second thread's idle.poll(...) wait.
        first.close();
        blockedBorrower.join(5_000);

        // Cast to Object: java.sql.SQLException implements Iterable<Throwable> (its exception-chain
        // iteration contract), which otherwise makes assertThat(...) ambiguous between AssertJ's
        // Iterable and generic-T overloads.
        assertThat((Object) blockedFailure.get())
                .as("the second borrow must succeed, never time out")
                .isNull();
        Connection second = blockedResult.get();
        assertThat(second).as("the second borrow must have obtained a connection").isNotNull();
        awaitGaugeValue(poolName, "pending", 0.0, Duration.ofSeconds(2));

        second.close();
    }

    @Test
    @DisplayName(
            "a timed-out borrow increments the borrow-timeout counter and records the borrow-wait "
                    + "timer")
    void timedOutBorrowIncrementsCounterAndRecordsTimer() throws SQLException {
        String poolName = "metrics-test-" + System.nanoTime();
        ConnectionPool pool = poolOf(1, 1, poolName);
        Connection borrowed = pool.getConnection();

        assertThatThrownBy(pool::getConnection).isInstanceOf(KekropDatabaseException.class);

        String scrape = KekropMetrics.scrape();
        assertThat(scrape).contains("db_pool_borrow_timeouts_total{pool=\"" + poolName + "\"} 1.0");
        // Two calls to getConnection() so far (the successful borrow above, plus the timed-out one)
        // —
        // the wait timer records both, never only the failures.
        assertThat(scrape).contains("db_pool_borrow_seconds_count{pool=\"" + poolName + "\"} 2");

        borrowed.close();
    }

    private static void assertGauge(
            @NotNull String poolName, @NotNull String which, double expected) {
        String metricName = "db_pool_connections_" + which;
        String scrape = KekropMetrics.scrape();
        assertThat(scrape).contains(metricName + "{pool=\"" + poolName + "\"} " + expected);
    }

    /**
     * Spin-asserts a gauge reaches {@code expected} within {@code timeout} — needed only for {@code
     * pending}, whose value depends on another thread's own scheduling, unlike
     * every other gauge/counter/timer in this class, which is read synchronously right after the call
     * that is known to have already changed it.
     */
    @SuppressWarnings("BusyWait")
    private static void awaitGaugeValue(
            @NotNull String poolName,
            @NotNull String which,
            double expected,
            @NotNull Duration timeout)
            throws InterruptedException {
        String target = "db_pool_connections_" + which + "{pool=\"" + poolName + "\"} " + expected;
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        @Nullable String lastScrape = null;
        while (System.nanoTime() < deadlineNanos) {
            lastScrape = KekropMetrics.scrape();
            if (lastScrape.contains(target)) {
                return;
            }
            Thread.sleep(20);
        }
        assertThat(lastScrape).as("scrape text within %s", timeout).contains(target);
    }
}
