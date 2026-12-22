package org.kekrop.it.web;

import java.util.concurrent.atomic.AtomicInteger;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;
import org.kekrop.web.Route;

/**
 * The bound-value validation oracle's own route: {@code GET /validation} binds a
 * query group and a header group, so a single request can violate the contract in several places at once.
 * The route method only echoes what it bound — reaching it at all is the proof that validation passed, and
 * {@link #INVOCATIONS} is how the IT suite proves a rejected request never reached it.
 *
 * <p>Every handler method is {@code static}: a controller is a routing table, never instantiated.
 */
@Route("/validation")
public final class ValidationController {

    /** Bumped once per invocation of {@link #search}; a rejected request must leave it unchanged. */
    public static final @NotNull AtomicInteger INVOCATIONS = new AtomicInteger();

    private ValidationController() {
    }

    /**
     * {@code GET /validation}: echoes {@code term:status:level:page:size:tenant}, {@code status} rendered as
     * {@code -} when the optional value was left out.
     */
    @Get
    public static @NotNull String search(@NotNull SearchQuery query, @NotNull TenantHeaders headers) {
        INVOCATIONS.incrementAndGet();
        ItemStatus status = query.status();
        return query.term() + ":" + (status == null ? "-" : status.name()) + ":" + query.level() + ":"
                + query.page() + ":" + query.size() + ":" + headers.tenant();
    }
}
