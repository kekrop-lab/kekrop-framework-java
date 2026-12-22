package org.kekrop.it.web.bad;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/**
 * Deliberately broken fixture: two methods both resolve to {@code GET /dup} — a build-time
 * ERROR ({@code Get}'s own Javadoc: "a duplicate path+verb across the whole application is a build-time
 * error").
 */
public final class DuplicateRouteController {

    private DuplicateRouteController() {
    }

    @Get("/dup")
    public static @NotNull String first() {
        return "first";
    }

    @Get("/dup")
    public static @NotNull String second() {
        return "second";
    }
}
