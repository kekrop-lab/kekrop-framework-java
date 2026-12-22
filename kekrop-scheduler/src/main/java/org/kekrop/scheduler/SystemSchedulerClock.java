package org.kekrop.scheduler;

import java.time.Duration;
import java.time.Instant;
import org.jetbrains.annotations.NotNull;

/** The real clock: UTC wall time and {@link Thread#sleep(Duration)}. */
final class SystemSchedulerClock implements SchedulerClock {

    // Sleeps in bounded slices and re-reads the wall clock after each, so a clock adjustment (NTP
    // step,
    // suspend/resume) moves a tick by at most one slice instead of by the whole wait.
    private static final Duration MAX_SLICE = Duration.ofMinutes(1);

    @Override
    public @NotNull Instant now() {
        return Instant.now();
    }

    @Override
    public void sleepUntil(@NotNull Instant deadline) throws InterruptedException {
        while (true) {
            Duration remaining = Duration.between(Instant.now(), deadline);
            if (remaining.isNegative() || remaining.isZero()) {
                return;
            }
            Thread.sleep(remaining.compareTo(MAX_SLICE) < 0 ? remaining : MAX_SLICE);
        }
    }
}
