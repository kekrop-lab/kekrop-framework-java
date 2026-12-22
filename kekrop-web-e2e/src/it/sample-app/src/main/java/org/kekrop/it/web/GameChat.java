package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The response body of {@link GameSocket}'s {@code @OnMessage("chat") @ToAddress} callback:
 * broadcast to every connection open on {@link #gameId()}'s own address — the oracle for
 * address isolation, since a connection open on a DIFFERENT address must never observe this message.
 */
public record GameChat(long gameId, @NotNull String text) {
}
