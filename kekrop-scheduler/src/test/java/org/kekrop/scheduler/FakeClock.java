package org.kekrop.scheduler;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import org.jetbrains.annotations.NotNull;

/**
 * A hand-driven {@link SchedulerClock}: time moves only when the test says so, so a test reaches a tick
 * without waiting a period. Pending deadlines are registered and dropped under the lock, so
 * {@link #pendingDeadlines()} is exact the moment {@link #advanceTo} returns.
 */
final class FakeClock implements SchedulerClock {

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition changed = lock.newCondition();
    private final List<Instant> deadlines = new ArrayList<>();
    private Instant now;

    FakeClock(@NotNull Instant start) {
        this.now = start;
    }

    @Override
    public @NotNull Instant now() {
        lock.lock();
        try {
            return now;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void sleepUntil(@NotNull Instant deadline) throws InterruptedException {
        lock.lock();
        try {
            if (!now.isBefore(deadline)) {
                return;
            }
            deadlines.add(deadline);
            try {
                while (now.isBefore(deadline)) {
                    changed.await();
                }
            } finally {
                deadlines.remove(deadline);
            }
        } finally {
            lock.unlock();
        }
    }

    void advanceTo(@NotNull Instant instant) {
        lock.lock();
        try {
            now = instant;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    void advanceBy(@NotNull Duration duration) {
        lock.lock();
        try {
            now = now.plus(duration);
            changed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** The deadlines threads are still waiting for, sorted. */
    @NotNull
    List<Instant> pendingDeadlines() {
        lock.lock();
        try {
            return deadlines.stream().filter(d -> now.isBefore(d)).sorted().toList();
        } finally {
            lock.unlock();
        }
    }
}
