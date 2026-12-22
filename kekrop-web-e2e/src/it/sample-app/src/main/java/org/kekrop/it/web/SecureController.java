package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Get;
import org.kekrop.web.Post;
import org.kekrop.web.Route;

/**
 * The interceptor oracle: {@link Secured @Secured} threads {@link SecuredInterceptor}'s own
 * produced value into the {@code user} parameter, and — on refusal — the interceptor's thrown {@link
 * org.kekrop.web.KekropUnauthorizedException} maps to {@code 401} the same way a controller method's
 * own thrown exception would.
 */
@Route("/secure")
public final class SecureController {

    private SecureController() {
    }

    /**
     * A body-taking route guarded by {@link Secured @Secured}: the interceptor runs before the body is read,
     * so a refusal is sent while the request body is still unread (Task #743's reproduction route).
     */
    @Post("/note")
    public static @NotNull BodyCapResult note(@Secured @NotNull String user, @NotNull @Body BodyCapPayload body) {
        return new BodyCapResult(body.data().length());
    }

    @Get("/whoami")
    public static @NotNull WhoAmI whoami(@Secured @NotNull String user) {
        return new WhoAmI(user);
    }
}
