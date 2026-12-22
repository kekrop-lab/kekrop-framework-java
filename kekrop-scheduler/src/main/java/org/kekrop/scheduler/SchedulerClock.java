package org.kekrop.scheduler;

import java.time.Instant;
import org.jetbrains.annotations.NotNull;

/**
 * The internal clock and sleeper seam (SCHEDULER-TIMING-5). Package-private on purpose: nothing outside
 * the module can substitute the clock; the module's tests drive ticks through it without waiting a period.
 */
interface SchedulerClock {

    @NotNull
    Instant now();

    /**
     * Blocks until {@link #now()} is not before {@code deadline}.
     *
     * @throws InterruptedException when the waiting thread is interrupted (how {@code stopping()} wakes a job)
     */
    void sleepUntil(@NotNull Instant deadline) throws InterruptedException;
}
