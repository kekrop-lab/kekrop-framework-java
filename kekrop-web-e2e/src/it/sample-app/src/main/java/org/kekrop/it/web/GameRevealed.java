package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The event {@link GameAdminController} sends unsolicited via
 * {@code KekropWeb.address(...).send(...)} — never a socket message's own return value, since nothing
 * ever arrived on the socket to trigger it: an ordinary HTTP request pushes this to every connection
 * open on {@link #gameId()}'s own address, the "master reveals a card" shape.
 */
public record GameRevealed(long gameId, @NotNull String card) {
}
