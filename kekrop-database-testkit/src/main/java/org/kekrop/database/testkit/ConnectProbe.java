package org.kekrop.database.testkit;

import java.io.IOException;
import java.io.Serial;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Waits until a database accepts a real JDBC connection: {@code DATABASE-TESTKIT-CONTAINERS-30}.
 *
 * <p>Package-private and free of Testcontainers types, so the retry rule is testable with a fake clock
 * and a fake sleeper, with no Docker.
 */
final class ConnectProbe {

    /** The pause between two attempts; short, because a ready container answers within moments. */
    private static final @NotNull Duration BACKOFF = Duration.ofMillis(500);

    /** The text {@link java.sql.DriverManager} uses when no registered driver accepts the URL. */
    private static final @NotNull String NO_DRIVER_MESSAGE = "No suitable driver";

    private ConnectProbe() {}

    /** One connection attempt: opens and closes one real connection. */
    interface Attempt {
        void connect() throws SQLException;
    }

    /** The only way the probe waits, so a test can replace time. */
    interface Sleeper {
        void sleep(@NotNull Duration pause) throws InterruptedException;
    }

    /**
     * Runs {@code attempt} until it succeeds, retrying only transport failures of connection
     * establishment (SQLState class {@code 08}, or an {@link IOException} in the cause chain).
     *
     * <p>The start probe's flavour: every failure surfaces as the unchecked {@link KekropTestkitException}.
     * The retry loop itself is {@link #retry}, shared with {@link RetryingDataSource}, which must throw
     * {@link SQLException} only.
     *
     * @param attempt   one connection attempt
     * @param deadline  how long to keep retrying
     * @param nanoClock a monotonic clock in nanoseconds
     * @param sleeper   how to pause between attempts
     * @throws KekropTestkitException on a failure that is not a transport failure (the cause attached,
     *                                with no retry), at the deadline (naming the last failure, which is
     *                                the cause), or on interruption (the interrupt flag restored)
     */
    static void await(
            @NotNull Attempt attempt,
            @NotNull Duration deadline,
            @NotNull LongSupplier nanoClock,
            @NotNull Sleeper sleeper) {
        try {
            retry(attempt, deadline, nanoClock, sleeper);
        } catch (SQLException failure) {
            throw toUnchecked(failure);
        }
    }

    /**
     * The unchecked flavour of a failure {@link #retry} threw: {@link Stopped} keeps its own message
     * and cause, anything else is a refusal that waiting cannot fix.
     */
    static @NotNull KekropTestkitException toUnchecked(@NotNull SQLException failure) {
        if (failure instanceof Stopped stopped) {
            return new KekropTestkitException(stopped.getMessage(), stopped.getCause());
        }
        return new KekropTestkitException(
                "The test database refused a connection for a reason waiting cannot fix: "
                        + failure.getMessage(),
                failure);
    }

    /**
     * Whether {@code failure} is a {@link Stopped} that gave up at the deadline, as opposed to an
     * interruption: the only outcome after which a fresh container is worth trying.
     */
    static boolean isDeadline(@NotNull SQLException failure) {
        return failure instanceof Stopped && !(failure.getCause() instanceof InterruptedException);
    }

    /**
     * The retry loop, with every failure as an {@link SQLException}: a non-transport failure is rethrown
     * as the very instance the attempt threw; at the deadline, or on interruption, a {@link Stopped}
     * (an {@code SQLException}) is thrown. A caller that is a JDBC consumer (a connection pool releases
     * its slot only on {@code SQLException}) needs exactly this.
     *
     * @throws SQLException the original failure when it is not a transport failure; a {@link Stopped}
     *                      at the deadline (its cause is the last failure, its SQLState that failure's)
     *                      or on interruption (the interrupt flag restored, the cause the interrupt)
     */
    static void retry(
            @NotNull Attempt attempt,
            @NotNull Duration deadline,
            @NotNull LongSupplier nanoClock,
            @NotNull Sleeper sleeper)
            throws SQLException {
        Objects.requireNonNull(attempt, "attempt");
        Objects.requireNonNull(deadline, "deadline");
        Objects.requireNonNull(nanoClock, "nanoClock");
        Objects.requireNonNull(sleeper, "sleeper");
        long start = nanoClock.getAsLong();
        while (true) {
            SQLException failure;
            try {
                attempt.connect();
                return;
            } catch (SQLException e) {
                failure = e;
            }
            if (!isTransport(failure)) {
                throw failure;
            }
            long remaining = deadline.toNanos() - (nanoClock.getAsLong() - start);
            if (remaining <= 0) {
                throw new Stopped(
                        "The test database did not accept a connection within "
                                + deadline.toSeconds()
                                + " s; the last failure: "
                                + failure.getMessage(),
                        failure.getSQLState(),
                        failure);
            }
            try {
                sleeper.sleep(Duration.ofNanos(Math.min(BACKOFF.toNanos(), remaining)));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new Stopped(
                        "Interrupted while waiting for the test database to accept a "
                                + "connection; the last failure: "
                                + failure.getMessage(),
                        failure.getSQLState(),
                        e);
            }
        }
    }

    /** The retry gave up (deadline or interrupt), as opposed to a failure that was simply not retried. */
    static final class Stopped extends SQLException {

        @Serial private static final long serialVersionUID = 1L;

        private Stopped(
                @NotNull String message, @Nullable String sqlState, @NotNull Throwable cause) {
            super(message, sqlState, cause);
        }
    }

    private static boolean isTransport(@NotNull SQLException failure) {
        // DriverManager reports "no driver" under SQLState 08001, a class that otherwise means a
        // transport failure; a driver that is absent never appears later, so it is not retried.
        String message = failure.getMessage();
        if (message != null && message.startsWith(NO_DRIVER_MESSAGE)) {
            return false;
        }
        String state = failure.getSQLState();
        if (state != null && state.startsWith("08")) {
            return true;
        }
        // The cause chain is bounded: a cyclic chain must not hang the probe.
        Throwable cause = failure.getCause();
        for (int depth = 0; cause != null && depth < 16; depth++, cause = cause.getCause()) {
            if (cause instanceof IOException) {
                return true;
            }
        }
        return false;
    }
}
