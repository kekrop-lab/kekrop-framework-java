package org.kekrop.web.handler.route.engine;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/** Engine-integration fixture: a route no other fixture controller declares. */
public final class DistinctBController {

    private DistinctBController() {}

    @Get("/b")
    public static @NotNull String get() {
        return "get";
    }
}
