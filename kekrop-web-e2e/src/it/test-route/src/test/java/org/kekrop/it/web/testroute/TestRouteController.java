package org.kekrop.it.web.testroute;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;
import org.kekrop.web.Route;

/**
 * The test-source-only acceptance target: a {@code @Route} controller declared
 * under {@code src/test/java}, with NO production-source counterpart at all - proving a consumer can
 * declare, weave and exercise a REST fixture entirely in test sources, per the "Consumer that
 * needs it" (kekrop-lab/dnd-helper/back/core).
 * <p>
 * {@link TestRouteAuthorized @TestRouteAuthorized} threads {@link TestRouteAuthInterceptor}'s own
 * produced value into {@code identity} - proving the interceptor ran; a missing/malformed {@code
 * Authorization} header proves the interceptor's own refusal path ({@link TestRouteRefusedException},
 * mapped to {@code 403}/{@code TEST_ROUTE_REFUSED}).
 */
@Route("/test-route")
public final class TestRouteController {

    private TestRouteController() {
    }

    @Get("/whoami")
    public static @NotNull TestRouteIdentity whoami(@TestRouteAuthorized @NotNull String identity) {
        return new TestRouteIdentity(identity);
    }
}
