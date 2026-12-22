package org.kekrop.it.idempotent;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Interceptor;
import org.kekrop.web.KekropUnauthorizedException;

/** Reads {@code X-User}; a request without it is refused with 401 before any idempotency check. */
public final class CallerInterceptor implements Interceptor<Caller> {

    public @NotNull Caller before(@NotNull UserHeaders headers) throws KekropUnauthorizedException {
        String user = headers.user();
        if (user == null || user.isBlank()) {
            throw new KekropUnauthorizedException("Missing X-User header.");
        }
        return new Caller(user);
    }
}
