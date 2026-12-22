package org.kekrop.monitor;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The base unchecked exception for every {@code kekrop-monitor} failure (MONITOR-EXCEPTION-1): a rejected
 * configuration value, or the service port failing to open.
 */
public class KekropMonitorException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler — same reasoning as {@code
     * KekropWebCoreException}'s own field: this class is never actually serialized, so an implicit,
     * shape-derived UID would only cost the strict-lint build's {@code [serial]} warning for no benefit.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropMonitorException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropMonitorException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
