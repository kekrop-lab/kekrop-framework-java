package org.kekrop.it.web.testroute;

import org.jetbrains.annotations.NotNull;

/**
 * The response body of {@code GET /test-route/whoami}: carries the value {@link
 * TestRouteAuthInterceptor}'s own {@code before(...)} produced.
 */
public record TestRouteIdentity(@NotNull String identity) {
}
