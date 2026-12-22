package org.kekrop.it.web.bad;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/**
 * Deliberately broken fixture: a non-{@code static} route handler method — a build-time
 * ERROR ({@code RouteTableBuilder#checkHandlerMethodIsStatic}).
 */
public final class NonStaticController {

    @Get("/not-static")
    public @NotNull String notStatic() {
        return "nope";
    }
}
