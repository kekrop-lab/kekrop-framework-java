package org.kekrop.it.conditionalget;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.ConditionalGet;
import org.kekrop.web.EntityTags;
import org.kekrop.web.Get;
import org.kekrop.web.Head;
import org.kekrop.web.Response;
import org.kekrop.web.Route;

/**
 * The consumer-shaped catalog: a {@code @Get @ConditionalGet} route and a {@code @Head @ConditionalGet}
 * route over the same data. Each computes the current tag, asks {@link EntityTags#matches} and answers the
 * not-modified outcome on a match, the normal body with the {@code ETag} header otherwise. All static: a
 * controller is a routing table.
 */
@Route("/catalog")
public final class CatalogController {

    private static final @NotNull Catalog DATA = new Catalog("Spring list", 12);

    private CatalogController() {
    }

    @Get
    @ConditionalGet
    public static @NotNull Response<Catalog> get(@NotNull CatalogHeaders headers) {
        return answer(headers);
    }

    @Head
    @ConditionalGet
    public static @NotNull Response<Catalog> head(@NotNull CatalogHeaders headers) {
        return answer(headers);
    }

    private static @NotNull Response<Catalog> answer(@NotNull CatalogHeaders headers) {
        String tag = "\"catalog-" + Integer.toHexString(DATA.hashCode()) + "\"";
        if (EntityTags.matches(headers.ifNoneMatch(), tag)) {
            return Response.notModified(tag);
        }
        return Response.of(DATA).header("ETag", tag);
    }
}
