package org.kekrop.web;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Ready-made exception mapping to HTTP {@code 400 Bad Request} ({@code WEB-ERROR-11}) — throw it
 * from a route handler method when the request itself
 * is malformed in a way the framework's own parsing does not already catch. The framework answers a
 * missing mandatory or unconvertible bound query/header/cookie value itself, as {@code 422}
 * ({@code REQUIRED} / {@code INVALID_VALUE} / {@code UNKNOWN_VALUE}), and an unconvertible path value as
 * {@code 404}; its own automatic {@code 400} remains for a malformed body or multipart framing. This
 * exception is for a domain-level "the request is invalid" the consumer's own code detects.
 */
@StatusCode(400)
@ErrorCode("BAD_REQUEST")
public class KekropBadRequestException extends KekropWebException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a detail message.
     *
     * @param message the addressed failure message
     */
    public KekropBadRequestException(@NotNull String message) {
        super(message);
    }

    /**
     * Creates the exception with a detail message and an underlying cause.
     *
     * @param message the addressed failure message
     * @param cause   the underlying cause
     */
    public KekropBadRequestException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
