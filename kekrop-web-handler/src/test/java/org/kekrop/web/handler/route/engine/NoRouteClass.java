package org.kekrop.web.handler.route.engine;

import org.jetbrains.annotations.NotNull;

/** Engine-integration fixture: a class without any route, standing for a module with no controller. */
public final class NoRouteClass {

    private NoRouteClass() {}

    public static @NotNull String plain() {
        return "plain";
    }
}
