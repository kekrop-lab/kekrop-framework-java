package org.kekrop.web.handler.route.engine;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/** Engine-integration fixture: declares GET /x, which {@link CollideAController} declares too. */
public final class CollideBController {

    private CollideBController() {}

    @Get("/x")
    public static @NotNull String two() {
        return "two";
    }
}
