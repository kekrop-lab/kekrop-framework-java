package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.net.SocketException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The connect-readiness probe of the container start, with no Docker and no real time.
 *
 * <p><b>The seam these tests are written against</b> (it does not exist yet; the Coder adds it as a
 * package-private class with no Testcontainers type in it, so {@code TestcontainersPostgres} stays the
 * one class that names them):
 * <pre>{@code
 * final class ConnectProbe {
 *     interface Attempt { void connect() throws SQLException; }        // opens and closes one real connection
 *     interface Sleeper { void sleep(Duration pause) throws InterruptedException; }
 *     static void await(Attempt attempt, Duration deadline, LongSupplier nanoClock, Sleeper sleeper);
 * }
 * }</pre>
 * {@code await} returns when an attempt succeeds, retries only the transport failures of
 * DATABASE-TESTKIT-CONTAINERS-30 after a {@code sleeper} pause, and otherwise throws {@link
 * KekropTestkitException}. The clock and the sleeper are the only sources of time, so a fake pair makes
 * every case deterministic.
 */
class ConnectProbeTest {

    private static final @NotNull Duration DEADLINE = Duration.ofSeconds(60);

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName(
            "a connection-exception failure (SQLState class 08) is retried and the probe then succeeds")
    void retriesAClass08FailureAndThenSucceeds() {
        FakeTime time = new FakeTime();
        ScriptedAttempt attempt =
                new ScriptedAttempt(
                        new SQLException("Connection reset", "08006"),
                        new SQLException("Connection reset", "08006"));

        ConnectProbe.await(attempt, DEADLINE, time::nanos, time::sleep);

        assertThat(attempt.calls).as("two failures and then the success").isEqualTo(3);
        assertThat(time.pauses)
                .as("a pause before each retry")
                .hasSize(2)
                .allMatch(pause -> pause.compareTo(Duration.ZERO) > 0);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName("a failure whose cause is an IOException is retried whatever its SQLState")
    void retriesAnIoExceptionCause() {
        FakeTime time = new FakeTime();
        ScriptedAttempt attempt =
                new ScriptedAttempt(
                        new SQLException(
                                "The connection attempt failed.",
                                "99999",
                                new SocketException("Connection reset")));

        ConnectProbe.await(attempt, DEADLINE, time::nanos, time::sleep);

        assertThat(attempt.calls).isEqualTo(2);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName(
            "an authentication failure (class 28) fails at once with the cause attached and no retry")
    void anAuthenticationFailureFailsAtOnce() {
        FakeTime time = new FakeTime();
        SQLException failure = new SQLException("password authentication failed", "28P01");
        ScriptedAttempt attempt = new ScriptedAttempt(failure);

        assertThatThrownBy(() -> ConnectProbe.await(attempt, DEADLINE, time::nanos, time::sleep))
                .isInstanceOf(KekropTestkitException.class)
                .hasCause(failure);
        assertThat(attempt.calls).isEqualTo(1);
        assertThat(time.pauses).isEmpty();
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName("an unknown database (3D000) fails at once with the cause attached and no retry")
    void anUnknownDatabaseFailsAtOnce() {
        FakeTime time = new FakeTime();
        SQLException failure = new SQLException("database \"test\" does not exist", "3D000");
        ScriptedAttempt attempt = new ScriptedAttempt(failure);

        assertThatThrownBy(() -> ConnectProbe.await(attempt, DEADLINE, time::nanos, time::sleep))
                .isInstanceOf(KekropTestkitException.class)
                .hasCause(failure);
        assertThat(attempt.calls).isEqualTo(1);
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName("a missing driver fails at once even though DriverManager gives it SQLState 08001")
    void aMissingDriverFailsAtOnceDespiteItsClass08State() {
        FakeTime time = new FakeTime();
        SQLException failure =
                new SQLException(
                        "No suitable driver found for jdbc:postgresql://localhost:1/test", "08001");
        ScriptedAttempt attempt = new ScriptedAttempt(failure);

        assertThatThrownBy(() -> ConnectProbe.await(attempt, DEADLINE, time::nanos, time::sleep))
                .isInstanceOf(KekropTestkitException.class)
                .hasCause(failure);
        assertThat(attempt.calls)
                .as("a driver that is not there does not appear later")
                .isEqualTo(1);
        assertThat(time.pauses).isEmpty();
    }

    // Pins DATABASE-TESTKIT-CONTAINERS-30
    @Test
    @DisplayName(
            "at the deadline the probe throws a KekropTestkitException naming the last connect failure")
    void atTheDeadlineItNamesTheLastFailure() {
        FakeTime time = new FakeTime();
        List<SQLException> failures = new ArrayList<>();
        ConnectProbe.Attempt alwaysDown =
                () -> {
                    SQLException failure =
                            new SQLException(
                                    "Connection reset, attempt " + (failures.size() + 1), "08006");
                    failures.add(failure);
                    throw failure;
                };

        Throwable thrown =
                catchThrowable(
                        () -> ConnectProbe.await(alwaysDown, DEADLINE, time::nanos, time::sleep));

        assertThat(thrown)
                .isInstanceOf(KekropTestkitException.class)
                .hasMessageContaining(failures.getLast().getMessage())
                .hasCause(failures.getLast());
        assertThat(failures.size()).as("it kept trying until the deadline").isGreaterThan(2);
        assertThat(time.elapsed())
                .as("and not past it by more than one pause")
                .isGreaterThanOrEqualTo(DEADLINE)
                .isLessThan(DEADLINE.plus(Duration.ofSeconds(10)));
    }

    /** Throws the scripted failures one per call, then succeeds on every later call. */
    private static final class ScriptedAttempt implements ConnectProbe.Attempt {

        private final @NotNull List<SQLException> failures;
        private int calls;

        private ScriptedAttempt(@NotNull SQLException... failures) {
            this.failures = List.of(failures);
        }

        @Override
        public void connect() throws SQLException {
            calls++;
            if (calls <= failures.size()) {
                throw failures.get(calls - 1);
            }
        }
    }

    /** A clock that moves only when the probe sleeps. */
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
}
