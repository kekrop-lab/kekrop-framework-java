package org.kekrop.it.web.variants;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.Variant;

/** Adds an item, itself a union, to the inventory. */
@Variant("inventory.add")
public record InventoryAdd(@NotNull Item item) implements Change {
}
