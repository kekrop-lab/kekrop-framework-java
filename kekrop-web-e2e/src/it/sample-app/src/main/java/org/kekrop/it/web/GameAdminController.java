package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Post;
import org.kekrop.web.Route;
import org.kekrop.web.core.server.KekropWeb;

/**
 * The unsolicited-sending oracle ("an event born outside any
 * message (an HTTP request, a timer, an admin action) is an explicit service call, not a parameter:
 * {@code KekropWeb.address("/game/" + cid).send(event)}"). An ordinary HTTP request — nothing ever
 * arrived on the socket — pushes an event straight to every connection open on {@link GameSocket}'s
 * own address, the "master reveals a card" shape.
 *
 * <p>Deliberately calls {@link KekropWeb#address(String)} directly, by hand — this is application
 * code the consumer writes, never generated: {@code kekrop-web-handler} generates a controller's own
 * dispatch, not the body of a handler method.
 */
@Route("/game-admin")
public final class GameAdminController {

    private GameAdminController() {
    }

    @Post("/{id}/reveal")
    public static @NotNull GameRevealed reveal(@NotNull IdPath id, @NotNull @Body RevealRequest body) {
        GameRevealed event = new GameRevealed(id.id(), body.card());
        KekropWeb.address("/game/" + id.id()).send(event);
        return event;
    }
}
