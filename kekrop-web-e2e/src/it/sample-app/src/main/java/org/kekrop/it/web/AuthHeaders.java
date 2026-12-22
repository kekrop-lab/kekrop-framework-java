package org.kekrop.it.web;

import org.jetbrains.annotations.Nullable;
import org.kekrop.web.Header;
import org.kekrop.web.HeaderGroup;

/**
 * Header group {@link SecuredInterceptor}'s own {@code before(...)} binds: reads the
 * inbound {@code Authorization} header an interceptor's produced-value/refusal path is proven against.
 */
@HeaderGroup
public interface AuthHeaders {

    @Header("Authorization")
    @Nullable String authorization();
}
