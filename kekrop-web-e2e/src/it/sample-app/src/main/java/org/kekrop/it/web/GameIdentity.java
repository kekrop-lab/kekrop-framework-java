package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The response body of {@link GameSocket}'s {@code @OnMessage("whoami") @ToSender} callback: a
 * message carries no headers of its own, so the only way {@link #player()} can equal the
 * value {@link GameWelcome} carried at connect time is that {@link SecuredInterceptor}'s produced
 * value was captured ONCE at connect and is being read back from the connection, never re-run per
 * message.
 */
public record GameIdentity(@NotNull String player) {
}
