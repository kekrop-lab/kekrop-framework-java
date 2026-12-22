package org.kekrop.it.idempotent;

import org.jetbrains.annotations.NotNull;

/** The JSON body of every order-creating route. */
public record OrderRequest(@NotNull String name) {
}
