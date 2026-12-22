package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The JSON request body of {@code POST /game-admin/{id}/reveal}: the card an ordinary HTTP
 * request asks {@link GameAdminController} to push to {@link GameSocket}'s own address, unsolicited.
 */
public record RevealRequest(@NotNull String card) {
}
