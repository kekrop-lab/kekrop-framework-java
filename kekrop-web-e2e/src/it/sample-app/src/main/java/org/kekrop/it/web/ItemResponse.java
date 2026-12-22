package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The JSON element type of {@link ItemController#page}'s own {@code KekropPage<ItemResponse>}
 * response: a distinct DTO from {@link Item} solely so the generated OpenAPI schema name
 * comes out {@code ItemResponsePage} (the {@code KekropPage<T>} naming rule,
 * WEB-E2E-SAMPLE-16), rather than an incidental
 * {@code ItemPage} a reused {@link Item} would produce.
 */
public record ItemResponse(long id, @NotNull String name) {
}
