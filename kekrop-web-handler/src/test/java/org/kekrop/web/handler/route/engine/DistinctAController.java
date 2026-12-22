package org.kekrop.web.handler.route.engine;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;
import org.kekrop.web.Post;

/** Engine-integration fixture: routes on two verbs, none colliding with {@link DistinctBController}. */
public final class DistinctAController {

    private DistinctAController() {}

    @Get("/a")
    public static @NotNull String read() {
        return "read";
    }

    @Post("/a")
    public static @NotNull String create() {
        return "create";
    }
}
