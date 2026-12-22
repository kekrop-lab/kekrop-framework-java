package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Patch;
import org.kekrop.web.Route;

/**
 * The tri-state body oracle's own route: {@code PATCH /hero-changes} takes a body of {@link
 * org.kekrop.web.PatchField} members and echoes the state of each, so a request shows whether a member was
 * left out, sent as {@code null} or sent with a value.
 *
 * <p>Every handler method is {@code static}: a controller is a routing table, never instantiated.
 */
@Route("/hero-changes")
public final class HeroChangesController {

    private HeroChangesController() {
    }

    /** {@code PATCH /hero-changes}: answers {@code name=<state>,title=<state>,level=<state>}. */
    @Patch
    public static @NotNull String change(@NotNull @Body HeroChangesRequest body) {
        return "name=" + PatchStates.of(body.name())
                + ",title=" + PatchStates.of(body.title())
                + ",level=" + PatchStates.of(body.level());
    }
}
