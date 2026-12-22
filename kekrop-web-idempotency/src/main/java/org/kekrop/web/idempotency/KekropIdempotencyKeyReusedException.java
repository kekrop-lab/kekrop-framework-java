package org.kekrop.web.idempotency;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;
import org.kekrop.web.core.problem.ProblemDetails;

/**
 * The refusal of a call whose key has a committed, unexpired record with another request fingerprint
 * (WEB-IDEMPOTENCY-FINGERPRINT-3): status {@code 422}, error code {@value #CODE}. The route was not run
 * and the record is unchanged.
 */
@StatusCode(422)
@ErrorCode(KekropIdempotencyKeyReusedException.CODE)
public final class KekropIdempotencyKeyReusedException extends KekropWebException {

    /** The documented error code of the {@code 422} (WEB-IDEMPOTENCY-FINGERPRINT-6). */
    public static final @NotNull String CODE = "IDEMPOTENCY_KEY_REUSED";

    @Serial private static final long serialVersionUID = 1L;

    /**
     * @param message the problem's detail, never {@code null}
     */
    public KekropIdempotencyKeyReusedException(@NotNull String message) {
        super(message);
    }

    /**
     * @param message the problem's detail, never {@code null}
     * @param cause   the underlying failure, may be {@code null}
     */
    public KekropIdempotencyKeyReusedException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }

    /** The problem response this refusal stands for: {@code 422}, code {@value #CODE}. */
    public @NotNull ProblemDetails problem() {
        return ProblemDetails.of(422, ProblemDetails.titleFor(422), getMessage(), CODE);
    }
}
