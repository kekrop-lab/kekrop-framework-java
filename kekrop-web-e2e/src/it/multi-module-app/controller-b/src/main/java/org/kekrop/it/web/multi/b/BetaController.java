package org.kekrop.it.web.multi.b;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/**
 * The -shape oracle's second, wholly independent controller module — no relation
 * whatsoever to {@code controller-a}'s own {@code AlphaController}.
 */
public final class BetaController {

    private BetaController() {
    }

    @Get("/beta")
    public static @NotNull String beta() {
        return "beta";
    }
}
