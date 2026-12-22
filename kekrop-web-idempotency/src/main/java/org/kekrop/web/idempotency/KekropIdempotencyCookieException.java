package org.kekrop.web.idempotency;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;
import org.kekrop.web.core.problem.ProblemDetails;

/**
 * The refusal of a route response that carries {@code Set-Cookie} (WEB-IDEMPOTENCY-HEADERS-4): status
 * {@code 500}, error code {@value #CODE}. Everything was rolled back and nothing was stored.
 */
@StatusCode(500)
@ErrorCode(KekropIdempotencyCookieException.CODE)
public final class KekropIdempotencyCookieException extends KekropWebException {

    /** The documented error code of the {@code 500} (WEB-IDEMPOTENCY-HEADERS-5). */
    public static final @NotNull String CODE = "IDEMPOTENCY_RESPONSE_SET_COOKIE";

    @Serial private static final long serialVersionUID = 1L;

    /**
     * @param message the problem's detail, never {@code null}
     */
    public KekropIdempotencyCookieException(@NotNull String message) {
        super(message);
    }

    /**
     * @param message the problem's detail, never {@code null}
     * @param cause   the underlying failure, may be {@code null}
     */
    public KekropIdempotencyCookieException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }

    /** The problem response this refusal stands for: {@code 500}, code {@value #CODE}. */
    public @NotNull ProblemDetails problem() {
        return ProblemDetails.of(500, ProblemDetails.titleFor(500), getMessage(), CODE);
    }
}
