package org.kekrop.it.web;

/**
 * The response body of {@link GameSocket}'s {@code @OnOpen @ToAddress} callback: broadcast
 * to every connection open on the same address (including the one that just connected, which is
 * already registered by the time {@code @OnOpen} runs) — proves {@code @OnOpen}'s fixed ordering,
 * {@code @ToSender} ({@link GameWelcome}) first, then {@code @ToAddress} (this record), second.
 */
public record GameJoined(long gameId) {
}
