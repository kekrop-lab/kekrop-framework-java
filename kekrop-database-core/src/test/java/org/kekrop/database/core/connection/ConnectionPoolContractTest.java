package org.kekrop.database.core.connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.metrics.KekropMetrics;

/**
 * Pins the parts of DATABASE-CORE-POOL-3 (default borrow timeout, interrupted wait), DATABASE-CORE-POOL-6
 * (a borrowed connection is aborted by {@code closeAll} and discarded when released afterwards),
 * DATABASE-CORE-POOL-7 (non-positive timeout and oversized pool rejected), DATABASE-CORE-METRICS-2 (the
 * borrow timer records a failing borrow) and DATABASE-CORE-METRICS-3 (the default pool name) that the
 * neighbouring pool suites leave open.
 */
@DisplayName("ConnectionPool contract (borrow wait, close-all, validation, naming)")
class ConnectionPoolContractTest {

    private static @NotNull ConnectionPool poolOf(
            int size, @NotNull List<FakeConnection.State> created) {
        ConnectionFactory factory =
                () -> {
                    FakeConnection.State state = new FakeConnection.State();
                    created.add(state);
                    return FakeConnection.create(state);
                };
        return new ConnectionPool(factory, size, 1, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName(
            "the default borrow timeout of the DriverManager-backed constructors is 30 seconds")
    void defaultBorrowTimeoutIsThirtySeconds() {
        assertThat(ConnectionPool.DEFAULT_BORROW_TIMEOUT_SECONDS).isEqualTo(30);
    }

    @Test
    @DisplayName(
            "an interrupted wait restores the interrupt flag and throws KekropDatabaseException")
    void interruptedWaitRestoresTheInterruptFlagAndThrows() throws SQLException {
        ConnectionPool pool = poolOf(1, new ArrayList<>());
        try (Connection borrowed = pool.getConnection()) {
            assertThat(borrowed).isNotNull();
            Thread.currentThread().interrupt();
            boolean flagRestored;
            try {
                assertThatThrownBy(pool::getConnection)
                        .isInstanceOf(KekropDatabaseException.class)
                        .hasMessageContaining("Interrupted")
                        .hasCauseInstanceOf(InterruptedException.class);
            } finally {
                // Reads and clears the flag so it cannot leak into the next test, even when an
                // assertion above failed.
                flagRestored = Thread.interrupted();
            }
            assertThat(flagRestored).as("interrupt flag restored").isTrue();
        }
    }

    @Test
    @DisplayName(
            "closeAll() aborts a still-borrowed connection and a later release discards it instead of "
                    + "re-queueing it")
    void closeAllAbortsABorrowedConnectionAndALaterReleaseDiscardsIt() throws SQLException {
        List<FakeConnection.State> created = new ArrayList<>();
        ConnectionPool pool = poolOf(1, created);
        Connection borrowed = pool.getConnection();

        pool.closeAll();
        int abortsAfterCloseAll = created.getFirst().abortCount.get();
        borrowed.close();

        assertThat(abortsAfterCloseAll)
                .as("best-effort abort of the borrowed connection")
                .isEqualTo(1);
        assertThat(created.getFirst().abortCount.get())
                .as("discarded on release")
                .isGreaterThan(abortsAfterCloseAll);
        assertThatThrownBy(pool::getConnection)
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("closed");
        assertThat(created).hasSize(1);
    }

    @Test
    @DisplayName(
            "construction rejects a non-positive borrow timeout and a pool size above the maximum")
    void constructionRejectsANonPositiveTimeoutAndAnOversizedPool() {
        ConnectionFactory factory = () -> FakeConnection.create(new FakeConnection.State());

        assertThatThrownBy(() -> new ConnectionPool(factory, 1, 0, TimeUnit.SECONDS))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() -> new ConnectionPool(factory, 1, -5, TimeUnit.SECONDS))
                .isInstanceOf(KekropDatabaseException.class);
        assertThatThrownBy(() ->
                        new ConnectionPool(
                                factory, ConnectionPool.MAX_POOL_SIZE + 1, 1, TimeUnit.SECONDS))
                .isInstanceOf(KekropDatabaseException.class);
    }

    @Test
    @DisplayName("the borrow timer records a borrow that throws as well as one that succeeds")
    void borrowTimerRecordsAFailingBorrow() throws SQLException {
        String poolName = "pool-contract-" + System.nanoTime();
        ConnectionFactory factory = () -> FakeConnection.create(new FakeConnection.State());
        ConnectionPool pool = new ConnectionPool(factory, 1, 1, TimeUnit.SECONDS, poolName);

        pool.getConnection().close();
        pool.closeAll();
        assertThatThrownBy(pool::getConnection).isInstanceOf(KekropDatabaseException.class);

        assertThat(KekropMetrics.scrape())
                .contains("db_pool_borrow_seconds_count{pool=\"" + poolName + "\"} 2");
    }

    @Test
    @DisplayName("a pool built without a name is tagged pool=default")
    void anUnnamedPoolIsTaggedDefault() {
        assertThat(ConnectionPool.DEFAULT_POOL_NAME).isEqualTo("default");

        new ConnectionPool(
                () -> FakeConnection.create(new FakeConnection.State()), 4, 1, TimeUnit.SECONDS);

        assertThat(KekropMetrics.scrape()).contains("db_pool_connections_max{pool=\"default\"}");
    }
}
