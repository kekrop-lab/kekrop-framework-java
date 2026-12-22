package org.kekrop.it.web.variants;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Variant;

/** Sets the character name. */
@Variant("set.name")
public record SetName(@NotNull String value) implements Change {
}
