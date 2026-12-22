package org.kekrop.metrics;

import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;

/**
 * {@link KekropTimer} backed by a Micrometer {@link Timer}. Final and package-private, so the Micrometer
 * type never leaves this package whatever this class holds; {@link KekropMetrics} is the only place that
 * constructs it (METRICS-ISOLATION-1).
 */
final class MicrometerTimer implements KekropTimer {

    private final @NotNull Timer delegate;

    MicrometerTimer(@NotNull Timer delegate) {
        this.delegate = delegate;
    }

    @Override
    public void record(@NotNull Duration duration) {
        delegate.record(duration);
    }

    @Override
    public void record(@NotNull Runnable block) {
        delegate.record(block);
    }

    @Override
    public <T> T record(@NotNull Supplier<T> block) {
        return delegate.record(block);
    }
}
