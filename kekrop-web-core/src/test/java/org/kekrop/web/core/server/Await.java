package org.kekrop.web.core.server;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.NotNull;

/**
 * Bounded wait for an effect that a server thread produces after the client already has its response
 * (an access-log line, a close callback): the only way to observe such an effect from the test thread is
 * to re-check it, because the framework exposes no completion signal for it.
 *
 * <p>The poll interval is short and the bound is always the caller's own, so a run that is already
 * satisfied costs one check and a run that never is fails at the stated deadline, never later.
 */
final class Await {

    private static final long POLL_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(10);

    private Await() {}

    /**
     * Re-checks {@code condition} until it holds or {@code timeoutMillis} has elapsed.
     *
     * @param condition the effect to wait for; evaluated on the calling thread
     * @param timeoutMillis the longest total wait, in milliseconds
     * @return {@code true} when the condition held, {@code false} when the bound was reached first
     * @throws InterruptedException when the waiting thread is interrupted
     */
    static boolean until(@NotNull BooleanSupplier condition, long timeoutMillis)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMillis * 1_000_000L;
        while (true) {
            if (condition.getAsBoolean()) {
                return true;
            }
            if (System.nanoTime() > deadline) {
                return false;
            }
            LockSupport.parkNanos(POLL_INTERVAL_NANOS);
            // parkNanos returns early on interrupt and leaves the flag set; surface it instead of
            // spinning.
            if (Thread.interrupted()) {
                throw new InterruptedException("interrupted while waiting for the condition");
            }
        }
    }
}
