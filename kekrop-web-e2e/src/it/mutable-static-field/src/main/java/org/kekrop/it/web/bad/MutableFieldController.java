package org.kekrop.it.web.bad;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/**
 * Deliberately broken fixture: a mutable (non-{@code final}) static field on a controller —
 * a build-time ERROR ({@code RouteTableBuilder#checkControllerFields}: "a static field in a server is
 * shared across every request thread").
 */
public final class MutableFieldController {

    private static int requestCount = 0;

    private MutableFieldController() {
    }

    @Get("/count")
    public static @NotNull String count() {
        requestCount++;
        return "count=" + requestCount;
    }
}
