package org.kekrop.it.web.testroute;

import org.jetbrains.annotations.Nullable;
import org.kekrop.web.Header;
import org.kekrop.web.HeaderGroup;

/**
 * Header group {@link TestRouteAuthInterceptor}'s own {@code before(...)} binds:
 * reads the inbound {@code Authorization} header the interceptor's produced-value/refusal path is proven
 * against, mirroring {@code kekrop-web-e2e}'s own {@code sample-app} {@code AuthHeaders}.
 */
@HeaderGroup
public interface TestRouteAuthHeaders {

    @Header("Authorization")
    @Nullable String authorization();
}
