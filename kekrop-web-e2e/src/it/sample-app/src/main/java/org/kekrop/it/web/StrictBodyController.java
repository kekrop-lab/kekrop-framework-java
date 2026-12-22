package org.kekrop.it.web;

import java.util.concurrent.atomic.AtomicInteger;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Patch;
import org.kekrop.web.Route;

/**
 * The strict-body oracle's own route: {@code PATCH /strict/characters} takes a {@link CharacterPatch}, a
 * {@code @StrictBody} type. {@link #INVOCATIONS} is how the IT suite proves a refused body never reached the
 * route.
 *
 * <p>Every handler method is {@code static}: a controller is a routing table, never instantiated.
 */
@Route("/strict")
public final class StrictBodyController {

    /** Bumped once per invocation of {@link #patch}; a refused body must leave it unchanged. */
    public static final @NotNull AtomicInteger INVOCATIONS = new AtomicInteger();

    private StrictBodyController() {
    }

    /** {@code PATCH /strict/characters}: answers {@code patched:<name>}, {@code -} when the name is absent. */
    @Patch("/characters")
    public static @NotNull String patch(@Body @NotNull CharacterPatch body) {
        INVOCATIONS.incrementAndGet();
        String name = body.name();
        return "patched:" + (name == null ? "-" : name);
    }
}
