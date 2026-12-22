package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.core.connection.ConnectionPool;

/**
 * What a failed connect through {@link RetryingDataSource} does to a real {@link ConnectionPool} that
 * reaches it. The pool opens physical connections through {@code DriverManager}, so a fake driver of a
 * private URL scheme hands the connect to a {@code RetryingDataSource} whose source fails with an
 * authentication error: that is the way a real pool ends up asking a {@code RetryingDataSource} for a
 * connection with no Docker in sight.
 *
 * <p>The pool gives a slot back when a connect throws {@link SQLException}; any unchecked exception
 * leaves the slot counted for a connection that never existed. So this test is the contract that {@code
 * RetryingDataSource} throws only {@code SQLException}: it fails by blocking on the leaked slot, which the
 * test bounds at a few seconds instead of the pool's 30 s borrow timeout.
 */
class RetryingDataSourcePoolSlotTest {

    private static final @NotNull String URL = "jdbc:qa961slot:db";
    private static final int POOL_SIZE = 2;

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName(
            "failed acquires through the retrying data source give their pool slots back: the pool still "
                    + "hands out its full size afterwards")
    void aFailedAcquireLeavesThePoolCountUnchanged() throws Exception {
        List<SQLException> failures = new ArrayList<>();
        for (int i = 0; i < POOL_SIZE; i++) {
            failures.add(new SQLException("password authentication failed", "28P01"));
        }
        BridgeDriver driver = new BridgeDriver(failures);
        DriverManager.registerDriver(driver);
        ConnectionPool pool = new ConnectionPool(URL, null, null, POOL_SIZE);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            for (int i = 0; i < POOL_SIZE; i++) {
                try {
                    pool.getConnection();
                    throw new AssertionError("the acquire " + i + " was meant to fail");
                } catch (SQLException | RuntimeException expected) {
                    // each failed acquire must leave the pool's count where it was
                }
            }

            Future<List<Connection>> acquiredAfterwards =
                    executor.submit(() -> {
                        List<Connection> held = new ArrayList<>();
                        for (int i = 0; i < POOL_SIZE; i++) {
                            held.add(pool.getConnection());
                        }
                        return held;
                    });

            try {
                assertThat(acquiredAfterwards.get(5, TimeUnit.SECONDS))
                        .as("the pool hands out its full size after the failures")
                        .hasSize(POOL_SIZE);
            } catch (TimeoutException blockedOnALeakedSlot) {
                throw new AssertionError(
                        "A failed acquire leaked its pool slot: a later acquire blocked "
                                + "instead of connecting (pool size "
                                + POOL_SIZE
                                + ", "
                                + POOL_SIZE
                                + " failures).",
                        blockedOnALeakedSlot);
            } catch (ExecutionException failed) {
                throw new AssertionError(
                        "A later acquire failed: " + failed.getCause(), failed.getCause());
            }
        } finally {
            executor.shutdownNow();
            pool.closeAll();
            DriverManager.deregisterDriver(driver);
        }
    }

    /** Answers the private URL scheme by asking a {@code RetryingDataSource} over a scripted source. */
    private static final class BridgeDriver implements Driver {

        private final @NotNull RetryingDataSource dataSource;

        private BridgeDriver(@NotNull List<SQLException> failuresBeforeSuccess) {
            int[] calls = {0};
            this.dataSource =
                    new RetryingDataSource(
                            () -> {
                                int call = calls[0]++;
                                if (call < failuresBeforeSuccess.size()) {
                                    throw failuresBeforeSuccess.get(call);
                                }
                                return connection();
                            },
                            Duration.ofSeconds(20),
                            System::nanoTime,
                            Thread::sleep);
        }

        @Override
        public @Nullable Connection connect(@NotNull String url, @Nullable Properties info)
                throws SQLException {
            return acceptsURL(url) ? dataSource.getConnection() : null;
        }

        @Override
        public boolean acceptsURL(@NotNull String url) {
            return url.startsWith("jdbc:qa961slot:");
        }

        @Override
        public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
            return new DriverPropertyInfo[0];
        }

        @Override
        public int getMajorVersion() {
            return 1;
        }

        @Override
        public int getMinorVersion() {
            return 0;
        }

        @Override
        public boolean jdbcCompliant() {
            return false;
        }

        @Override
        public Logger getParentLogger() {
            return Logger.getGlobal();
        }
    }

    private static @NotNull Connection connection() {
        return (Connection)
                Proxy.newProxyInstance(
                        RetryingDataSourcePoolSlotTest.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "close", "abort" -> null;
                                    case "isClosed" -> false;
                                    case "isValid" -> true;
                                    case "hashCode" -> System.identityHashCode(proxy);
                                    case "equals" -> proxy == args[0];
                                    case "toString" -> "FakeConnection";
                                    default ->
                                            throw new SQLException(
                                                    "the fake connection does not support "
                                                            + method.getName());
                                });
    }
}
