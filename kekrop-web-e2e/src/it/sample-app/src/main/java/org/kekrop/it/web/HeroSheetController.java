package org.kekrop.it.web;

import java.util.concurrent.atomic.AtomicInteger;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.Post;
import org.kekrop.web.Route;

/**
 * The wrong-JSON-type body oracle's own route: {@code POST /hero-sheets} takes a body whose members are all
 * {@code @Nullable}, so a request can only be refused for the type of a member, never for a missing one.
 * {@link #INVOCATIONS} is how the IT suite proves a refused request never reached the route.
 *
 * <p>Every handler method is {@code static}: a controller is a routing table, never instantiated.
 */
@Route("/hero-sheets")
public final class HeroSheetController {

    /** Bumped once per invocation of {@link #submit}; a refused request must leave it unchanged. */
    public static final @NotNull AtomicInteger INVOCATIONS = new AtomicInteger();

    private HeroSheetController() {
    }

    /** {@code POST /hero-sheets}: answers the strength it bound, {@code -} when there is none. */
    @Post
    public static @NotNull String submit(@NotNull @Body HeroSheetRequest body) {
        INVOCATIONS.incrementAndGet();
        AbilityScoresRequest scores = body.abilityScores();
        Integer strength = scores == null ? null : scores.strength();
        return strength == null ? "-" : strength.toString();
    }
}
