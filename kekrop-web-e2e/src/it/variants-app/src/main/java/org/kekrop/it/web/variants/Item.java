package org.kekrop.it.web.variants;

import org.kekrop.web.Variants;

/** The nested union: an item told apart by the {@code kind} property. */
@Variants(by = "kind")
public sealed interface Item permits ExistingItem, NewItem {
}
