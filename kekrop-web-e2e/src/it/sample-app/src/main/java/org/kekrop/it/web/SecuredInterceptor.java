package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Interceptor;
import org.kekrop.web.KekropUnauthorizedException;

/**
 * The {@link Interceptor} implementation {@link Secured @Secured} declares: reads the
 * inbound {@code Authorization} header via {@link AuthHeaders} and either produces the caller's own
 * identity (a {@code Bearer <token>} header) or refuses the request by throwing {@link
 * KekropUnauthorizedException} (mapped to {@code 401} by that exception's own {@code @StatusCode}).
 */
public final class SecuredInterceptor implements Interceptor<String> {

    private static final @NotNull String BEARER_PREFIX = "Bearer ";

    // KekropUnauthorizedException is declared in `throws` even though it is unchecked — the same
    // build-time-read `throws` clause requirement DispatcherGenerator applies to a controller method's
    // own thrown exceptions (RouteTableBuilder#resolveFailureCodes) also applies to an interceptor's
    // own before(...) (DispatcherGenerator#buildInterceptorCalls collects both into the same throwable
    // set, most-specific-first).
    public @NotNull String before(@NotNull AuthHeaders headers) throws KekropUnauthorizedException {
        String authorization = headers.authorization();
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            throw new KekropUnauthorizedException("Missing or invalid Authorization header.");
        }
        return authorization.substring(BEARER_PREFIX.length());
    }
}
