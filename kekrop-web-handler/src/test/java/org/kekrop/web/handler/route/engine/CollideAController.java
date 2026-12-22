package org.kekrop.web.handler.route.engine;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/** Engine-integration fixture: declares GET /x, which {@link CollideBController} declares too. */
public final class CollideAController {

    private CollideAController() {}

    @Get("/x")
    public static @NotNull String one() {
        return "one";
    }
}
