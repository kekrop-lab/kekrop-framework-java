package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The response body of {@code GET /secure/whoami}: carries the value {@link
 * SecuredInterceptor}'s own {@code before(...)} produced.
 */
public record WhoAmI(@NotNull String user) {
}
