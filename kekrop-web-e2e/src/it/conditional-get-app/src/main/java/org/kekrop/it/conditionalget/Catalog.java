package org.kekrop.it.conditionalget;

import org.jetbrains.annotations.NotNull;

/** The catalog body both routes answer with. */
public record Catalog(@NotNull String title, int books) {
}
