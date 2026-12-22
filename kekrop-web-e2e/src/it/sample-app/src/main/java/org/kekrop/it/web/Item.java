package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * A JSON response body: proves a route handler's DTO return type is serialized as JSON.
 */
public record Item(long id, @NotNull String name) {
}
