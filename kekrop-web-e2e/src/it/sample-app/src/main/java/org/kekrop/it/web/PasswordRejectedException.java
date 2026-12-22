package org.kekrop.it.web;

import java.io.Serial;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropViolation;
import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;

/**
 * The exact target shape the illustrative example names (its "Requested capability"
 * section): an application exception with {@code @StatusCode(422)} + {@code @ErrorCode} and TWO
 * violations, proving {@code errors} carries every violation at once rather than only the first.
 * Thrown unconditionally by {@link ItemController#rejectPassword}, a dedicated
 * route existing solely to prove this exception end to end.
 */
@StatusCode(422)
@ErrorCode("PASSWORD_REJECTED")
public final class PasswordRejectedException extends KekropWebException {

    @Serial
    private static final long serialVersionUID = 1L;

    PasswordRejectedException() {
        super("Password does not meet the rules.",
                List.of(KekropViolation.of("TOO_SHORT", "password"), KekropViolation.of("COMMON", "password")));
    }
}
