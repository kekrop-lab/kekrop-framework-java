package org.kekrop.web;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Ready-made exception mapping to HTTP {@code 403 Forbidden} ({@code WEB-ERROR-11}) — throw it
 * (typically from an interceptor's own {@code
 * before(...)}) when the caller's identity is known but is not allowed to
 * perform this request, as distinct from {@link KekropUnauthorizedException} (401), where the identity
 * itself was never established.
 */
@StatusCode(403)
@ErrorCode("FORBIDDEN")
public class KekropForbiddenException extends KekropWebException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropForbiddenException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropForbiddenException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
