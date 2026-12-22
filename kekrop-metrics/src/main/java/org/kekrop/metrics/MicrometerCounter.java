package org.kekrop.metrics;

import io.micrometer.core.instrument.Counter;
import org.jetbrains.annotations.NotNull;

/**
 * {@link KekropCounter} backed by a Micrometer {@link Counter}. Final and package-private, so the Micrometer
 * type never leaves this package whatever this class holds; {@link KekropMetrics} is the only place that
 * constructs it (METRICS-ISOLATION-1).
 */
final class MicrometerCounter implements KekropCounter {

    private final @NotNull Counter delegate;

    MicrometerCounter(@NotNull Counter delegate) {
        this.delegate = delegate;
    }

    @Override
    public void increment() {
        delegate.increment();
    }

    @Override
    public void increment(double amount) {
        // A counter only grows (METRICS-API-6); Micrometer would accept a negative or non-finite
        // amount silently.
        if (amount < 0 || !Double.isFinite(amount)) {
            throw new IllegalArgumentException(
                    "METRICS-API-6: a counter increment must be finite and not negative, got "
                            + amount);
        }
        delegate.increment(amount);
    }
}
