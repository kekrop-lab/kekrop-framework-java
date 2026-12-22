package org.kekrop.it.web.multi.a;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/**
 * The -shape oracle's first, wholly independent controller module.
 */
public final class AlphaController {

    private AlphaController() {
    }

    @Get("/alpha")
    public static @NotNull String alpha() {
        return "alpha";
    }
}
