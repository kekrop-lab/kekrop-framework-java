package org.kekrop.it.web.bad;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;
import org.kekrop.web.PathGroup;

/**
 * Deliberately broken fixture: the route that makes the build reach {@link Trick} (a path parameter).
 */
public final class TrickController {

    private TrickController() {
    }

    /** The path group binding {@link Trick}. */
    @PathGroup
    public interface TrickPath {

        @NotNull Trick trick();
    }

    @Get("/tricks/{trick}")
    public static @NotNull String show(@NotNull TrickPath path) {
        return path.trick().name();
    }
}
