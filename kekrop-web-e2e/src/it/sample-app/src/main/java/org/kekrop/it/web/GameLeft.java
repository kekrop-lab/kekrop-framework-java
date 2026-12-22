package org.kekrop.it.web;

/**
 * The response body of {@link GameSocket}'s {@code @OnClose @ToAddress} callback:
 * broadcast to whoever is still connected on this address once the closing connection has ALREADY been
 * removed from the registry ({@code KekropSocketHandler#onClose}'s own guarantee) — the closing
 * connection itself never observes this message.
 */
public record GameLeft(long gameId) {
}
