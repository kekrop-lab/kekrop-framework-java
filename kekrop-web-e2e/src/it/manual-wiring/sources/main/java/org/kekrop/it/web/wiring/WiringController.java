package org.kekrop.it.web.wiring;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/** The route both modules of the manual-wiring sandbox compile from the same source. */
public final class WiringController {

    private WiringController() {
    }

    @Get("/wiring")
    public static @NotNull String hello() {
        return "hello";
    }
}
