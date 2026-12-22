package org.kekrop.it.web.badvariant;

import org.kekrop.web.Variants;

/** Deliberately broken fixture: a union whose only permitted subtype is a class, not a record. */
@Variants(by = "type")
public sealed interface Shape permits Circle {
}
