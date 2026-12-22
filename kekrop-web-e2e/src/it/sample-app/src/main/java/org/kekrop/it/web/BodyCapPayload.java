package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * A JSON request body sized precisely by its own caller: every scenario in
 * {@code BodySizeAndHeaderLimitsIT} builds its own {@code data} value at an exact byte length, so this
 * carries nothing but the one field a size-cap probe needs.
 */
public record BodyCapPayload(@NotNull String data) {
}
