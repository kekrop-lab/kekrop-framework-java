package org.kekrop.web.core.server;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Delayed;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;

/**
 * Delayed actions on socket connections. One daemon thread, shared by the JVM, only counts down: each
 * due action runs on its own virtual thread, because ending a connection can run a user's {@code
 * onClose}. A cancelled action is dropped from the queue at once, so it keeps nothing reachable.
 */
final class SocketTimer {

    private static final @NotNull ScheduledThreadPoolExecutor SCHEDULER = newScheduler();

    private SocketTimer() {}

    /**
     * Runs {@code action} once, after {@code delay}, unless the returned future is cancelled first.
     *
     * @param delay  how long to wait
     * @param action what to run
     * @return the handle that cancels the pending action
     */
    static @NotNull Future<?> schedule(@NotNull Duration delay, @NotNull Runnable action) {
        return SCHEDULER.schedule(
                () -> {
                    Thread.ofVirtual().name("kekrop-socket-timer-action").start(action);
                },
                delay.toNanos(),
                TimeUnit.NANOSECONDS);
    }

    /**
     * The actions still waiting for their time, for a test to see that nothing is left behind.
     *
     * @return a snapshot, in no particular order
     */
    static @NotNull List<Delayed> pendingActions() {
        return SCHEDULER.getQueue().stream().map(Delayed.class::cast).toList();
    }

    private static @NotNull ScheduledThreadPoolExecutor newScheduler() {
        ScheduledThreadPoolExecutor scheduler =
                new ScheduledThreadPoolExecutor(
                        1, Thread.ofPlatform().daemon().name("kekrop-socket-timer").factory());
        scheduler.setRemoveOnCancelPolicy(true);
        return scheduler;
    }
}
