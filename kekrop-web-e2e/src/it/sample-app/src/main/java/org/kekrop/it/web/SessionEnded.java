package org.kekrop.it.web;

import org.jetbrains.annotations.Nullable;

/**
 * What one run of the {@code @OnClose} method of {@link SessionSocket} observed.
 *
 * @param removed whether the connection it received was the instance kept at {@code @OnOpen}
 * @param failure what {@code close} or {@code send} on the ended connection threw, {@code null} if nothing
 */
public record SessionEnded(boolean removed, @Nullable String failure) {
}
