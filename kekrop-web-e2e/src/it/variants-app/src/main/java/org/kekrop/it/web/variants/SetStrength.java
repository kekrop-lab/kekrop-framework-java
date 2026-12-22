package org.kekrop.it.web.variants;

import org.kekrop.web.Variant;

/** Sets the strength score. */
@Variant("set.strength")
public record SetStrength(int value) implements Change {
}
