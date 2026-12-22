package org.kekrop.web.core.multipart;

import java.io.Serial;
import java.util.concurrent.TimeoutException;
import org.jetbrains.annotations.NotNull;

/**
 * Raised on a request body read whose average rate fell below the configured minimum
 * ({@code WEB-CORE-BODY-6}). A dedicated type, not a plain {@link TimeoutException}, so the request
 * dispatcher answers {@code 408} for this violation only: a connector idle timeout or a timeout inside an
 * application handler keeps its own behaviour. Lives beside the other body-read exceptions
 * ({@link KekropPayloadTooLargeException}) because {@link MultipartParser} must recognise it too.
 */
public final class KekropBodyRateTooLowException extends TimeoutException {

    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates the exception for one rate violation.
     *
     * @param message what was measured against which minimum, never {@code null}
     */
    public KekropBodyRateTooLowException(@NotNull String message) {
        super(message);
    }

    /**
     * Whether {@code failure} or any of its causes is a {@link KekropBodyRateTooLowException}. Why a
     * cause-chain walk: the violation reaches its handler wrapped by the layer that read the body (for
     * example in an {@link java.io.IOException}, or in the {@link java.io.UncheckedIOException}
     * {@link MultipartParser} rethrows it as).
     *
     * @param failure the failure to inspect, never {@code null}
     * @return {@code true} if a minimum-rate violation is in the cause chain
     */
    public static boolean isCausedBy(@NotNull Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof KekropBodyRateTooLowException) {
                return true;
            }
        }
        return false;
    }
}
