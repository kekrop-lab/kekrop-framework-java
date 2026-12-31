package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Delete;
import org.kekrop.web.Post;
import org.kekrop.web.Route;

/**
 * Acts on the connections {@link SessionSocket} keeps, from ordinary HTTP requests.
 */
@Route("/session")
public final class SessionRoutes {

    private SessionRoutes() {
    }

    @Delete("/current")
    public static void signOut(@Secured @NotNull String user) {
        SessionSocket.signOut(user);
    }

    @Post("/notice")
    public static void notice(@Secured @NotNull String user, @NotNull @Body SessionNotice notice) {
        SessionSocket.notify(user, notice);
    }
}
