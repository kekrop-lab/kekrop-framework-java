package org.kekrop.it.web.variants;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Variant;

/** An item that is new, by its name and locale. */
@Variant("new")
public record NewItem(@NotNull String name, @NotNull String locale) implements Item {
}
