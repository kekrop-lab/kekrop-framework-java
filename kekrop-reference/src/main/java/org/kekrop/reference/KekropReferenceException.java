package org.kekrop.reference;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Raised when the reference-data collections cannot be built (REFERENCE-FAILURE-1 to REFERENCE-FAILURE-9).
 * The message states the violated rule and the enum constants or classes involved, and the exception is
 * unchecked (REFERENCE-FAILURE-9). The load is not cached on failure, so every later access to
 * {@link References} raises it again (REFERENCE-LOADING-3).
 */
public class KekropReferenceException extends RuntimeException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a message naming the violated rule.
     *
     * @param message what went wrong, never {@code null}
     */
    public KekropReferenceException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a message and the underlying cause.
     *
     * @param message what went wrong, never {@code null}
     * @param cause   the underlying failure, or {@code null} if none
     */
    public KekropReferenceException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
