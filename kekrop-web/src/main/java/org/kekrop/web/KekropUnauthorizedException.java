package org.kekrop.web;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Ready-made exception mapping to HTTP {@code 401 Unauthorized} ({@code WEB-ERROR-11}) — throw it
 * (typically from an interceptor's own {@code
 * before(...)}) when the caller's identity was not established at all.
 */
@StatusCode(401)
@ErrorCode("UNAUTHORIZED")
public class KekropUnauthorizedException extends KekropWebException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropUnauthorizedException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropUnauthorizedException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
