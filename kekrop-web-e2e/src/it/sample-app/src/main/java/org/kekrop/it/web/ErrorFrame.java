package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The generated dispatcher's own automatic error shape ("a
 * socket has no status code — a failed handler, an unknown {@code type} label and an unparseable
 * message all send the SAME {@code {"type":"error","reason":...}} shape back to the sender, and the
 * connection stays open"). Never written by {@link GameSocket} itself — this is
 * {@code kekrop-web-handler}'s own generated fallback, parsed here only so the test can assert on it.
 */
public record ErrorFrame(@NotNull String type, @NotNull String reason) {
}
