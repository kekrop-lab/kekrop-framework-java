package org.kekrop.web.handler.route.engine;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/**
 * Engine-integration fixture for the first of two consecutive runs: declares GET /x, the route
 * {@link SecondRunController} declares too, so a route leaking from run one into run two would collide.
 */
public final class FirstRunController {

    private FirstRunController() {}

    @Get("/x")
    public static @NotNull String first() {
        return "first";
    }
}
