package org.kekrop.it.web.testroute;

import java.io.Serial;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.ErrorCode;
import org.kekrop.web.KekropWebException;
import org.kekrop.web.StatusCode;

/**
 * The {@code @StatusCode}/{@code @ErrorCode} refusal {@link
 * TestRouteAuthInterceptor#before} throws when the inbound request carries no valid {@code Authorization}
 * header - proving that a consumer-declared exception thrown from a TEST-woven route's own interceptor
 * maps to its declared status and machine-readable code exactly like a production route's would.
 */
@StatusCode(403)
@ErrorCode("TEST_ROUTE_REFUSED")
public final class TestRouteRefusedException extends KekropWebException {

    @Serial
    private static final long serialVersionUID = 1L;

    TestRouteRefusedException(@NotNull String message) {
        super(message);
    }
}
