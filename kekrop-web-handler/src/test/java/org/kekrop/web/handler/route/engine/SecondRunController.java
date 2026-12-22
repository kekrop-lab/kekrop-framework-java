package org.kekrop.web.handler.route.engine;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/** Engine-integration fixture for the second of two consecutive runs; see {@link FirstRunController}. */
public final class SecondRunController {

    private SecondRunController() {}

    @Get("/x")
    public static @NotNull String second() {
        return "second";
    }
}
