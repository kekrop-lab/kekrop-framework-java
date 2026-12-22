package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The response body of {@link ValidationSocket}'s {@code @OnOpen @ToSender} callback: the rendered
 * connect-time bindings, so an accepted handshake proves every value was bound.
 */
public record ValidationWelcome(@NotNull String summary) {
}
