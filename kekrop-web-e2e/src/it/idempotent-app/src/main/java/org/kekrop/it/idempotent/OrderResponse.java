package org.kekrop.it.idempotent;

import org.jetbrains.annotations.NotNull;

/** The JSON body an order route answers: the row it created or changed. */
public record OrderResponse(long id, @NotNull String name) {
}
