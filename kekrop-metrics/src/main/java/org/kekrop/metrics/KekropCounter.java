package org.kekrop.metrics;

/**
 * A monotonically increasing count: there is deliberately no {@code decrement}/{@code reset}; a value
 * that must go down or be reset is a {@link KekropMetrics#gauge gauge} (METRICS-API-12). Obtained from
 * {@link KekropMetrics#counter(String, String...)}.
 */
public interface KekropCounter {

    /**
     * Increments this counter by one.
     */
    void increment();

    /**
     * Increments this counter by {@code amount}.
     * <p>Contract: METRICS-API-6.
     *
     * @param amount the amount to add; must be finite and not negative
     * @throws IllegalArgumentException if {@code amount} is negative, {@link Double#NaN} or infinite
     */
    void increment(double amount);
}
