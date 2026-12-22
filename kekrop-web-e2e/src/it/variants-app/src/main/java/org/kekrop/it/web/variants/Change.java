package org.kekrop.it.web.variants;

import org.kekrop.web.Variants;

/** The union of the sheet changes, told apart by the {@code type} property. */
@Variants(by = "type")
public sealed interface Change permits SetStrength, SetName, InventoryAdd {
}
