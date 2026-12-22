package org.kekrop.it.web;

import java.io.Serial;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.KekropViolation;
import org.kekrop.web.KekropWebException;

/**
 * Carries NO {@code @StatusCode}/{@code @ErrorCode} at all, and is deliberately NEVER declared in a
 * route handler method's own {@code throws} clause — genuinely unmapped, exactly the shape {@code
 * DispatcherGenerator} never emits a dedicated catch for (WEB-HANDLER-DISPATCHER-1/WEB-HANDLER-CONNECT-1's "no
 * dedicated catch for a plain 500"), so it propagates to {@code kekrop-web-core}'s own top-level safety net and answers
 * a fixed {@code ProblemDetails.internalServerError()} (the existing safety rule stays). Carries a non-empty violation list on
 * purpose — the whole point of this fixture is proving that even an exception WITH violations never
 * leaks them once the response has fallen to the generic {@code 500} path. Thrown by {@link
 * ItemController#create} for the deliberate {@code "boom"} sentinel.
 */
public final class UnmappedViolationCarryingException extends KekropWebException {

    @Serial
    private static final long serialVersionUID = 1L;

    UnmappedViolationCarryingException(@NotNull String secretDetail) {
        super(secretDetail, List.of(KekropViolation.of("SHOULD_NEVER_SURFACE")));
    }
}
