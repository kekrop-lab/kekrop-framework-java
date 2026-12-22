package org.kekrop.it.web.variants;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Variant;

/** An item that is already known, by its id. */
@Variant("existing")
public record ExistingItem(@NotNull String id) implements Item {
}
