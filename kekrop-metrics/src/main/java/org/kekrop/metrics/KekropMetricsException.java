package org.kekrop.metrics;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;

/**
 * The base unchecked exception for every framework metrics error (METRICS-EXCEPTION-1,
 * METRICS-EXCEPTION-2). Thrown by {@link KekropMetrics} when a caller's own tag arguments do not shape a
 * valid key/value list.
 */
public class KekropMetricsException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler: this class is never actually serialized, so the
     * value carries no compatibility history.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropMetricsException(@NotNull String message) {
        super(message);
    }
}
