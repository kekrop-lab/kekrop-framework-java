package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Post;

/** A route over a body of JDK value types. */
public final class ValueTypesController {

    private ValueTypesController() {
    }

    @Post("/value-types")
    public static @NotNull ValueTypesResult bind(@Body @NotNull ValueTypes body) {
        return new ValueTypesResult(body.describe());
    }
}
