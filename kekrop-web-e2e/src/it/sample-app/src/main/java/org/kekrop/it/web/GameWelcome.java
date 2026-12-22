package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The response body of {@link GameSocket}'s {@code @OnOpen @ToSender} callback: carries
 * the connect-time path binding and {@link SecuredInterceptor}'s own connect-time produced value,
 * proving both the path-template binding and the connect-time interceptor reach the very first message
 * a client sees.
 */
public record GameWelcome(long gameId, @NotNull String player) {
}
