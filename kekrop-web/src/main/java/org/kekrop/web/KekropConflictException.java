package org.kekrop.web;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Ready-made exception mapping to HTTP {@code 409 Conflict} ({@code WEB-ERROR-11}) — throw it from
 * a route handler method when the request cannot
 * be completed because it conflicts with the resource's current state (e.g. a duplicate creation, or
 * a concurrent-write conflict the consumer's own domain code detected).
 */
@StatusCode(409)
@ErrorCode("CONFLICT")
public class KekropConflictException extends KekropWebException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropConflictException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropConflictException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
