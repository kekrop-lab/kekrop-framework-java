package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The inbound {@code @OnMessage("chat")} message DTO: the remainder of a
 * {@code {"type":"chat",...}} frame, parsed once the {@code type} discriminator has already selected
 * {@link GameSocket}'s {@code chat} callback.
 */
public record ChatMessage(@NotNull String text) {
}
