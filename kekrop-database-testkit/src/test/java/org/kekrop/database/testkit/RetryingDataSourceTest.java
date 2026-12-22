package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.SocketException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The {@code DataSource} the container-mode fixture opens each test's {@code KekropDatabase} through, with
 * no Docker and no real time.
 *
 * <p><b>The seam these tests are written against</b> (it does not exist yet; the Coder adds it as a
 * package-private class that reuses {@link ConnectProbe}):
 * <pre>{@code
 * final class RetryingDataSource implements javax.sql.DataSource {
 *     interface ConnectionSource { Connection open() throws SQLException; }   // one plain connect
 *     static final Duration CONNECT_DEADLINE = Duration.ofSeconds(20);
 *     RetryingDataSource(ConnectionSource source, Duration deadline, LongSupplier nanoClock,
 *                        ConnectProbe.Sleeper sleeper);
 *     Connection getConnection() throws SQLException;   // every other DataSource method may be unsupported
 * }
 * }</pre>
 * {@code getConnection()} applies the transport-only rule of DATABASE-TESTKIT-CONTAINERS-30 to each connect
 * and returns the connection of the first attempt that succeeds.
 */
class RetryingDataSourceTest {

    private static final @NotNull Duration DEADLINE = Duration.ofSeconds(20);

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName("the per-connect deadline is 20 seconds")
    void theConnectDeadlineIsTwentySeconds() {
        assertThat(RetryingDataSource.CONNECT_DEADLINE).isEqualTo(Duration.ofSeconds(20));
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName(
            "a class 08 failure is retried and the connection of the successful attempt is returned")
    void retriesAClass08FailureAndReturnsTheConnection() throws SQLException {
        FakeTime time = new FakeTime();
        Connection connection = new StubConnection().connection();
        Script script =
                new Script(
                        connection,
                        new SQLException("Connection reset", "08006"),
                        new SQLException("Connection reset", "08006"));
        RetryingDataSource dataSource =
                new RetryingDataSource(script::open, DEADLINE, time::nanos, time::sleep);

        Connection returned = dataSource.getConnection();

        assertThat(returned).isSameAs(connection);
        assertThat(script.calls).isEqualTo(3);
        assertThat(time.pauses).hasSize(2);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName("a failure with an IOException cause is retried whatever its SQLState")
    void retriesAnIoExceptionCause() throws SQLException {
        FakeTime time = new FakeTime();
        Connection connection = new StubConnection().connection();
        Script script =
                new Script(
                        connection,
                        new SQLException(
                                "The connection attempt failed.",
                                "99999",
                                new SocketException("Connection reset")));
        RetryingDataSource dataSource =
                new RetryingDataSource(script::open, DEADLINE, time::nanos, time::sleep);

        assertThat(dataSource.getConnection()).isSameAs(connection);
        assertThat(script.calls).isEqualTo(2);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName(
            "an authentication failure fails at once as the original SQLException, with no retry")
    void aNonTransportFailureFailsAtOnce() {
        FakeTime time = new FakeTime();
        SQLException failure = new SQLException("password authentication failed", "28P01");
        Script script = new Script(new StubConnection().connection(), failure);
        RetryingDataSource dataSource =
                new RetryingDataSource(script::open, DEADLINE, time::nanos, time::sleep);

        assertThatThrownBy(dataSource::getConnection).isSameAs(failure);
        assertThat(script.calls).isEqualTo(1);
        assertThat(time.pauses).isEmpty();
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName(
            "at the deadline it throws an SQLException naming the deadline and the last failure, keeping "
                    + "that failure as the cause and its SQLState")
    void atTheDeadlineItNamesTheLastFailure() {
        FakeTime time = new FakeTime();
        List<SQLException> failures = new ArrayList<>();
        RetryingDataSource.ConnectionSource alwaysDown =
                () -> {
                    SQLException failure =
                            new SQLException(
                                    "Connection reset, attempt " + (failures.size() + 1), "08006");
                    failures.add(failure);
                    throw failure;
                };
        RetryingDataSource dataSource =
                new RetryingDataSource(alwaysDown, DEADLINE, time::nanos, time::sleep);

        assertThatThrownBy(dataSource::getConnection)
                .isInstanceOf(SQLException.class)
                .isNotInstanceOf(RuntimeException.class)
                .hasMessageContaining("20")
                .hasMessageContaining("Connection reset, attempt " + failures.size())
                .hasCause(failures.getLast())
                .satisfies(thrown ->
                        assertThat(((SQLException) thrown).getSQLState()).isEqualTo("08006"));
        assertThat(time.elapsed())
                .isGreaterThanOrEqualTo(DEADLINE)
                .isLessThan(DEADLINE.plus(Duration.ofSeconds(10)));
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-31
    @Test
    @DisplayName(
            "an interrupt while waiting restores the interrupt flag and throws an SQLException")
    void anInterruptRestoresTheFlagAndThrowsAnSqlException() {
        Script script =
                new Script(
                        new StubConnection().connection(),
                        new SQLException("Connection reset", "08006"));
        RetryingDataSource dataSource =
                new RetryingDataSource(
                        script::open,
                        DEADLINE,
                        new FakeTime()::nanos,
                        pause -> {
                            throw new InterruptedException("stop");
                        });

        try {
            assertThatThrownBy(dataSource::getConnection)
                    .isInstanceOf(SQLException.class)
                    .isNotInstanceOf(RuntimeException.class);
            assertThat(Thread.currentThread().isInterrupted())
                    .as("the interrupt flag is restored")
                    .isTrue();
        } finally {
            assertThat(Thread.interrupted())
                    .as("the interrupt flag is cleared for later tests")
                    .isTrue();
        }
    }

    /** Throws the scripted failures one per call, then returns {@code connection}. */
    private static final class Script {

        private final @NotNull Connection connection;
        private final @NotNull List<SQLException> failures;
        private int calls;

        private Script(@NotNull Connection connection, @NotNull SQLException... failures) {
            this.connection = connection;
            this.failures = List.of(failures);
        }

        private @NotNull Connection open() throws SQLException {
            calls++;
            if (calls <= failures.size()) {
                throw failures.get(calls - 1);
            }
            return connection;
        }
    }

    /** A clock that moves only when the retry sleeps. */
    private static final class FakeTime {

        private long nanos;
        private final @NotNull List<Duration> pauses = new ArrayList<>();

        private long nanos() {
            return nanos;
        }

        private void sleep(@NotNull Duration pause) {
            pauses.add(pause);
            nanos += pause.toNanos();
        }

        private @NotNull Duration elapsed() {
            return Duration.ofNanos(nanos);
        }
    }

    /** A connection that is only ever handed back, never used. */
    private static final class StubConnection {

        private @NotNull Connection connection() {
            return (Connection)
                    java.lang.reflect.Proxy.newProxyInstance(
                            RetryingDataSourceTest.class.getClassLoader(),
                            new Class<?>[] {Connection.class},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "hashCode" -> System.identityHashCode(proxy);
                                        case "equals" -> proxy == args[0];
                                        case "toString" -> "StubConnection";
                                        default ->
                                                throw new UnsupportedOperationException(
                                                        method.getName());
                                    });
        }
    }
}
