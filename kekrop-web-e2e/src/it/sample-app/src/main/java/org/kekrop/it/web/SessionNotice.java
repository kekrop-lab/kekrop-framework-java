package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * A message of {@link SessionSocket}, also the body of the notice route of {@link SessionRoutes}.
 */
public record SessionNotice(@NotNull String text) {
}
