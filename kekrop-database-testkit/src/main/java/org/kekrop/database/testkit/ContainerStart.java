package org.kekrop.database.testkit;

import java.sql.SQLException;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Starts a container and proves it reachable, recreating it once when its mapped port keeps resetting
 * connections: {@code DATABASE-TESTKIT-CONTAINERS-30}.
 *
 * <p>Package-private and free of Testcontainers types, so the recreation rule is testable with fake
 * containers, a fake clock and a fake sleeper, with no Docker.
 */
final class ContainerStart {

    private ContainerStart() {}

    /**
     * Launches a container and probes it for {@code deadline}. When the probe gives up at the deadline
     * with transport failures only, closes that container, launches exactly one more and probes it the
     * same way. Any other failure closes the container and propagates at once, with no recreation.
     *
     * <p>The first container is closed before the second is launched. A failure to close a container is
     * suppressed onto the failure being thrown and never masks it.
     *
     * @param launcher    starts one fresh container
     * @param probeTarget one connect attempt against the given container
     * @param deadline    how long to probe each container
     * @param nanoClock   a monotonic clock in nanoseconds
     * @param sleeper     how to pause between attempts
     * @return the container that accepted a connection, owned by the caller, who must close it
     * @throws KekropTestkitException when the probe fails for a reason other than the deadline, or when
     *                                the second container also reaches the deadline (its last failure is
     *                                the cause, the first container's last failure is suppressed)
     */
    static TestcontainersDatabaseProvider.@NotNull ContainerHandle start(
            @NotNull Supplier<TestcontainersDatabaseProvider.ContainerHandle> launcher,
            @NotNull
                    Function<TestcontainersDatabaseProvider.ContainerHandle, ConnectProbe.Attempt>
                            probeTarget,
            @NotNull Duration deadline,
            @NotNull LongSupplier nanoClock,
            ConnectProbe.@NotNull Sleeper sleeper) {
        Objects.requireNonNull(launcher, "launcher");
        Objects.requireNonNull(probeTarget, "probeTarget");
        Objects.requireNonNull(deadline, "deadline");
        Objects.requireNonNull(nanoClock, "nanoClock");
        Objects.requireNonNull(sleeper, "sleeper");

        TestcontainersDatabaseProvider.ContainerHandle first = launcher.get();
        Throwable firstFailure;
        try {
            ConnectProbe.retry(probeTarget.apply(first), deadline, nanoClock, sleeper);
            return first;
        } catch (SQLException failure) {
            if (!ConnectProbe.isDeadline(failure)) {
                throw closeAndFail(first, ConnectProbe.toUnchecked(failure));
            }
            firstFailure = failure.getCause();
        } catch (RuntimeException failure) {
            throw closeAndFail(first, failure);
        }

        // Only a stalled port proxy lands here, and it is persistent per container: waiting longer
        // cannot cure it, a fresh container can. Stop the first before launching, never hold two.
        RuntimeException stopFailure = closeQuietly(first);
        TestcontainersDatabaseProvider.ContainerHandle second;
        try {
            second = launcher.get();
        } catch (RuntimeException failure) {
            throw withEarlierFailures(failure, firstFailure, stopFailure);
        }
        try {
            ConnectProbe.retry(probeTarget.apply(second), deadline, nanoClock, sleeper);
            return second;
        } catch (SQLException failure) {
            throw closeAndFail(
                    second,
                    withEarlierFailures(
                            ConnectProbe.toUnchecked(failure), firstFailure, stopFailure));
        } catch (RuntimeException failure) {
            throw closeAndFail(second, withEarlierFailures(failure, firstFailure, stopFailure));
        }
    }

    private static <T extends RuntimeException> @NotNull T withEarlierFailures(
            @NotNull T failure,
            @Nullable Throwable firstFailure,
            @Nullable RuntimeException stopFailure) {
        if (firstFailure != null) {
            failure.addSuppressed(firstFailure);
        }
        if (stopFailure != null) {
            failure.addSuppressed(stopFailure);
        }
        return failure;
    }

    private static <T extends RuntimeException> @NotNull T closeAndFail(
            TestcontainersDatabaseProvider.@NotNull ContainerHandle container, @NotNull T failure) {
        return withEarlierFailures(failure, null, closeQuietly(container));
    }

    private static @Nullable RuntimeException closeQuietly(
            TestcontainersDatabaseProvider.@NotNull ContainerHandle container) {
        try {
            container.close();
            return null;
        } catch (RuntimeException stopFailure) {
            return stopFailure;
        }
    }
}
