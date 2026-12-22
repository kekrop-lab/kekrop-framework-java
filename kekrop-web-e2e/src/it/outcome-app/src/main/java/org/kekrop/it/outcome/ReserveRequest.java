package org.kekrop.it.outcome;

import org.jetbrains.annotations.NotNull;

/** The JSON body of every slot route; the slot name {@code taken} or {@code closed} is refused. */
public record ReserveRequest(@NotNull String slot) {
}
