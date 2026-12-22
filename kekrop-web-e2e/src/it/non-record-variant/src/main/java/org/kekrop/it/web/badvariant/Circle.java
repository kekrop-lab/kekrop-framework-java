package org.kekrop.it.web.badvariant;

import org.kekrop.web.Variant;

/** Deliberately broken fixture: a variant that is a final class, which a variant must never be. */
@Variant("circle")
public final class Circle implements Shape {
}
