package org.kekrop.it.idempotent;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.jetbrains.annotations.NotNull;

/**
 * Switches the suites use to steer the routes of {@link OrderController}; held here, not on the controller,
 * because a controller carries no mutable static state.
 */
public final class Probes {

    /** How often {@code POST /orders/flaky} ran; its first run fails. */
    public static final @NotNull AtomicInteger FLAKY_RUNS = new AtomicInteger();

    /** How often {@code POST /orders/conflicting} ran; its first run throws a 409 exception. */
    public static final @NotNull AtomicInteger CONFLICT_RUNS = new AtomicInteger();

    /** Counted down when {@code POST /orders/slow} has started and holds its transaction open. */
    public static final @NotNull AtomicReference<CountDownLatch> SLOW_STARTED =
            new AtomicReference<>(new CountDownLatch(1));

    /** {@code POST /orders/slow} waits for this to be counted down before it answers. */
    public static final @NotNull AtomicReference<CountDownLatch> SLOW_RELEASE =
            new AtomicReference<>(new CountDownLatch(1));

    private Probes() {
    }

    /** Brings every switch back to its initial state; called before each test. */
    public static void reset() {
        FLAKY_RUNS.set(0);
        CONFLICT_RUNS.set(0);
        SLOW_STARTED.set(new CountDownLatch(1));
        SLOW_RELEASE.set(new CountDownLatch(1));
    }
}
