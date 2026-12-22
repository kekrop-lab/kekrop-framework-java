package org.kekrop.it.web.badvariant;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Post;

/** Deliberately broken fixture: the route that makes the build reach {@link Shape} (a {@code @Body}). */
public final class ShapeController {

    private ShapeController() {
    }

    @Post("/shapes")
    public static @NotNull String draw(@NotNull @Body Shape body) {
        return body.toString();
    }
}
