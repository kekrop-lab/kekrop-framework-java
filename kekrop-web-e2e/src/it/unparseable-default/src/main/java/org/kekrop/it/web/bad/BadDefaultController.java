package org.kekrop.it.web.bad;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Get;

/**
 * Deliberately broken fixture: the only route referencing {@link BadDefaultQuery} — the
 * build-time-triggering {@code @Get} that makes {@code RouteTableBuilder} actually validate it.
 */
public final class BadDefaultController {

    private BadDefaultController() {
    }

    @Get("/bad-default")
    public static @NotNull String list(@NotNull BadDefaultQuery query) {
        return "limit=" + query.limit();
    }
}
