package org.kekrop.web.idempotency;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;
import org.kekrop.web.core.problem.ProblemDetails;

/**
 * The refusal of a call that waited longer than {@code wait-timeout-seconds} for the first call with the
 * same (route, scope, key) to end (WEB-IDEMPOTENCY-WAIT-3): status {@code 409}, error code
 * {@value #CODE}. The route was not run and nothing was stored for the refused call. As a {@link
 * KekropWebException} with {@link StatusCode} and {@link ErrorCode}, a route that lets it escape answers
 * the same problem response {@link #problem()} describes.
 */
@StatusCode(409)
@ErrorCode(KekropIdempotencyInProgressException.CODE)
public final class KekropIdempotencyInProgressException extends KekropWebException {

    /** The documented error code of the {@code 409} (WEB-IDEMPOTENCY-WAIT-3). */
    public static final @NotNull String CODE = "IDEMPOTENCY_KEY_IN_PROGRESS";

    @Serial private static final long serialVersionUID = 1L;

    /**
     * @param message the problem's detail, never {@code null}
     */
    public KekropIdempotencyInProgressException(@NotNull String message) {
        super(message);
    }

    /**
     * @param message the problem's detail, never {@code null}
     * @param cause   the underlying failure, may be {@code null}
     */
    public KekropIdempotencyInProgressException(
            @NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }

    /** The problem response this refusal stands for: {@code 409}, code {@value #CODE}. */
    public @NotNull ProblemDetails problem() {
        return ProblemDetails.of(409, ProblemDetails.titleFor(409), getMessage(), CODE);
    }
}
