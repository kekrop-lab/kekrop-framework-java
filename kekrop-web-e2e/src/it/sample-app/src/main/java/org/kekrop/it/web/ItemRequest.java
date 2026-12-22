package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * A JSON request body: proves a {@code @Body} parameter is parsed from an incoming JSON
 * request.
 */
public record ItemRequest(@NotNull String name) {
}
