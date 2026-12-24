package org.kekrop.it.outcome;

import java.util.concurrent.atomic.AtomicInteger;

import org.jetbrains.annotations.NotNull;

/**
 * Counters the suites read to see whether a route ran; held here, not on the controller, because a controller
 * carries no mutable static state.
 */
public final class Probes {

    /** How often {@code POST /slots/reserve} (the {@code @Idempotent} route) ran. */
    public static final @NotNull AtomicInteger RESERVE_RUNS = new AtomicInteger();

    /** How often {@code POST /slots/book} (the route without {@code @Idempotent}) ran. */
    public static final @NotNull AtomicInteger BOOK_RUNS = new AtomicInteger();

    /** How often {@code POST /slots/release} (the {@code @Idempotent} route without a success body) ran. */
    public static final @NotNull AtomicInteger RELEASE_RUNS = new AtomicInteger();

    private Probes() {
    }

    /** Brings every counter back to zero; called before each test. */
    public static void reset() {
        RESERVE_RUNS.set(0);
        BOOK_RUNS.set(0);
        RELEASE_RUNS.set(0);
    }
}
