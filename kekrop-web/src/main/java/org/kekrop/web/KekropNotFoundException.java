package org.kekrop.web;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Ready-made exception mapping to HTTP {@code 404 Not Found} ({@code WEB-ERROR-11}) — throw it from
 * a route handler method when the requested
 * resource genuinely does not exist.
 */
@StatusCode(404)
@ErrorCode("NOT_FOUND")
public class KekropNotFoundException extends KekropWebException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropNotFoundException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropNotFoundException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
