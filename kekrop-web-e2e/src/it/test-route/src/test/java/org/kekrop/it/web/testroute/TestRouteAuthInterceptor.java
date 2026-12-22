package org.kekrop.it.web.testroute;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Interceptor;

/**
 * The {@link Interceptor} implementation {@link TestRouteAuthorized @TestRouteAuthorized} declares:
 * reads the inbound {@code Authorization} header via {@link TestRouteAuthHeaders} and
 * either produces the caller's own identity (a {@code Bearer <token>} header) or refuses the request by
 * throwing {@link TestRouteRefusedException} (mapped to {@code 403}/{@code TEST_ROUTE_REFUSED} by that
 * exception's own {@code @StatusCode}/{@code @ErrorCode}) - the SAME produced-value/refusal shape {@code
 * kekrop-web-e2e}'s own {@code sample-app} {@code SecuredInterceptor} proves for a PRODUCTION route,
 * proven here for a route woven ONLY into {@code target/test-classes} by {@code generate-test}.
 */
public final class TestRouteAuthInterceptor implements Interceptor<String> {

    private static final @NotNull String BEARER_PREFIX = "Bearer ";

    // TestRouteRefusedException is declared in `throws` even though it is unchecked - the same
    // build-time-read `throws` clause requirement DispatcherGenerator applies to a controller method's
    // own thrown exceptions also applies to an interceptor's own before(...).
    public @NotNull String before(@NotNull TestRouteAuthHeaders headers) throws TestRouteRefusedException {
        String authorization = headers.authorization();
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            throw new TestRouteRefusedException("Missing or invalid Authorization header.");
        }
        return authorization.substring(BEARER_PREFIX.length());
    }
}
