package org.kekrop.metrics;

import java.time.Duration;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;

/**
 * A duration/count distribution: every {@code record} overload counts one occurrence and adds its duration
 * to this timer's running total (METRICS-API-4). Obtained from
 * {@link KekropMetrics#timer(String, String...)}.
 */
public interface KekropTimer {

    /**
     * Records one occurrence that took {@code duration}.
     *
     * @param duration the elapsed duration to record
     */
    void record(@NotNull Duration duration);

    /**
     * Times {@code block}'s own execution and records the elapsed duration as one occurrence — the
     * convenience for timing a block of code without measuring the duration by hand.
     *
     * @param block the block to run and time
     * @throws RuntimeException whatever {@code block} throws, unchanged; the elapsed time is still recorded
     *                          as one occurrence (METRICS-API-14)
     */
    void record(@NotNull Runnable block);

    /**
     * Times {@code block}'s own execution, records the elapsed duration as one occurrence, and
     * returns {@code block}'s own result.
     *
     * @param <T>   the type {@code block} produces
     * @param block the block to run and time
     * @return {@code block}'s own result
     * @throws RuntimeException whatever {@code block} throws, unchanged; the elapsed time is still recorded
     *                          as one occurrence (METRICS-API-14)
     */
    <T> T record(@NotNull Supplier<T> block);
}
