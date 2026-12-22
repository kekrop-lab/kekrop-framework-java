package org.kekrop.it.web;

import java.util.concurrent.atomic.AtomicInteger;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Body;
import org.kekrop.web.MaxBodySize;
import org.kekrop.web.Post;
import org.kekrop.web.Route;

/**
 * The non-multipart request-body-size-cap oracle: proves
 * {@code RequestDispatchHandler}'s global cap and the per-route {@code @MaxBodySize}
 * override through the REAL generated {@code @Body} JSON binding and a real started server,
 * never a hand-registered route the way {@code kekrop-web-core}'s own unit-level
 * {@code BodySizeLimitEndToEndTest} already does.
 *
 * <p>Every handler method is {@code static}: a controller is a routing table, never instantiated (the
 * same discipline every other controller in this sandbox follows).
 */
@Route("/body-cap")
public final class BodyCapController {

    /**
     * The per-route override {@link #wide} declares — exposed as a constant so the test that expects a
     * body up to (but not exceeding) this size never repeats the literal.
     */
    public static final long WIDE_MAX_BODY_SIZE_BYTES = 5L * 1024 * 1024;

    /**
     * Bumped exactly once per successful {@link #narrow} invocation. A body-cap violation is refused
     * entirely inside {@code kekrop-web-core}'s own dispatch path, before this method (or its generated
     * wrapper) is ever reached — this counter is how the IT suite proves that, rather than merely
     * inferring it from the response status.
     */
    public static final @NotNull AtomicInteger DEFAULT_ROUTE_INVOCATIONS = new AtomicInteger();

    private BodyCapController() {
    }

    /** No {@code @MaxBodySize}: this route keeps using the server's own configured global default. */
    @Post("/narrow")
    public static @NotNull BodyCapResult narrow(@NotNull @Body BodyCapPayload body) {
        DEFAULT_ROUTE_INVOCATIONS.incrementAndGet();
        return new BodyCapResult(body.data().length());
    }

    /**
     * Carries a per-route {@code @MaxBodySize} override wider than the server's own global
     * default — widens for this route only, never narrows the sibling {@link #narrow} route.
     */
    @Post("/wide")
    @MaxBodySize(WIDE_MAX_BODY_SIZE_BYTES)
    public static @NotNull BodyCapResult wide(@NotNull @Body BodyCapPayload body) {
        return new BodyCapResult(body.data().length());
    }
}
