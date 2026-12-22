package org.kekrop.it.scheduler;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;

import org.jetbrains.annotations.NotNull;

/**
 * The in-memory record of the running application (SCHEDULER-E2E-MECHANISM-4): job runs and module moments on
 * one monotonic clock ({@link System#nanoTime()}), read directly by the suite.
 */
public final class RunRecord {

    /** One recorded moment: who, what, and when on the monotonic clock. */
    public record Event(@NotNull String subject, @NotNull String kind, long nanos) {
    }

    public static final String RUN_START = "run-start";
    public static final String RUN_END = "run-end";
    public static final String INIT = "init";
    public static final String STARTED = "started";
    public static final String STOPPING = "stopping";
    public static final String SHUTDOWN = "shutdown";

    private static final ConcurrentLinkedQueue<Event> EVENTS = new ConcurrentLinkedQueue<>();

    /** Held closed while the slow job runs so the suite decides when its in-progress run may end. */
    private static final CountDownLatch SLOW_GATE = new CountDownLatch(1);

    private RunRecord() {
    }

    public static void add(@NotNull String subject, @NotNull String kind) {
        EVENTS.add(new Event(subject, kind, System.nanoTime()));
    }

    /** A snapshot of every event recorded so far, in recording order. */
    public static @NotNull List<Event> events() {
        return List.copyOf(EVENTS);
    }

    public static @NotNull CountDownLatch slowGate() {
        return SLOW_GATE;
    }
}
