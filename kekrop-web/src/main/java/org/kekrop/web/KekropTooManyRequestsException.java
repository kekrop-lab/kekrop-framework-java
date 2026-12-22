package org.kekrop.web;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Ready-made exception mapping to HTTP {@code 429 Too Many Requests} — throw it from a
 * route handler method or an {@link Interceptor} implementation's own {@code before(...)} to refuse a
 * request, naming how long the client should wait before retrying. Sets its own {@code Retry-After}
 * response header (RFC 9110 §10.2.3), in whole seconds, via
 * {@link KekropWebException#header(String, String)} — the motivating case for that general header
 * mechanism, never its scope boundary. The class also declares that header with {@link ResponseHeader},
 * so every operation listing it documents {@code Retry-After} as a required integer number of seconds
 * ({@code WEB-ERROR-12}); that declaration changes nothing on the wire.
 *
 * <p><b>{@code final}, unlike the module's other five ready-made exceptions.</b> Both constructors call
 * the inherited {@link KekropWebException#header(String, String)} to attach {@code Retry-After} — an
 * instance-method call from a constructor that javac's {@code this-escape} lint
 * ({@code -Xlint:all}) flags on any non-{@code final} class, since a further subclass's own fields would
 * not yet be initialized at that point. {@code header(...)} is itself {@code final} and touches no
 * subclass state, so the risk the lint guards against does not actually apply here — but sealing this
 * leaf class is the smallest fix that satisfies the lint honestly, with no consumer need for a deeper
 * subclass of a fixed, single-purpose {@code 429} exception.
 */
@StatusCode(429)
@ErrorCode("TOO_MANY_REQUESTS")
@ResponseHeader(
        name = "Retry-After",
        type = int.class,
        doc = "Seconds the client should wait before retrying the request.")
public final class KekropTooManyRequestsException extends KekropWebException {

    @Serial private static final long serialVersionUID = 1L;

    private static final @NotNull String RETRY_AFTER_HEADER = "Retry-After";

    /**
     * Creates the exception with a detail message and the number of seconds the client should wait
     * before retrying, written as the {@code Retry-After} response header.
     *
     * @param message    the addressed failure message
     * @param retryAfter the number of seconds to wait before retrying, strictly positive
     * @throws IllegalArgumentException if {@code retryAfter} is not strictly positive
     */
    public KekropTooManyRequestsException(@NotNull String message, int retryAfter) {
        super(message);
        header(RETRY_AFTER_HEADER, validatedRetryAfterSeconds(retryAfter));
    }

    /**
     * Creates the exception with a detail message, an underlying cause, and the number of seconds the
     * client should wait before retrying, written as the {@code Retry-After} response header.
     *
     * @param message    the addressed failure message
     * @param cause      the underlying cause
     * @param retryAfter the number of seconds to wait before retrying, strictly positive
     * @throws IllegalArgumentException if {@code retryAfter} is not strictly positive
     */
    public KekropTooManyRequestsException(
            @NotNull String message, @Nullable Throwable cause, int retryAfter) {
        super(message, cause);
        header(RETRY_AFTER_HEADER, validatedRetryAfterSeconds(retryAfter));
    }

    /**
     * Validates {@code retryAfter} is strictly positive (a client cannot honestly be told to wait zero
     * or a negative number of seconds) and renders it as the plain decimal string {@code Retry-After}
     * itself expects (RFC 9110 §10.2.3: {@code delay-seconds}).
     */
    private static @NotNull String validatedRetryAfterSeconds(int retryAfter) {
        if (retryAfter <= 0) {
            throw new IllegalArgumentException(
                    "KekropTooManyRequestsException: retryAfter must be"
                            + " strictly positive (seconds), got "
                            + retryAfter
                            + ".");
        }
        return Integer.toString(retryAfter);
    }
}
