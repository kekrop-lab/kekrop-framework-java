package org.kekrop.it.web;

import org.jetbrains.annotations.Nullable;

/**
 * The response body of {@code GET /items/{id}/echo}: carries back one value from each of
 * the four parameter sources (path, query, header, cookie) in a single round trip, proving all four are
 * bound in the same request.
 */
public record EchoResult(long id, @Nullable String filter, int limit, @Nullable String echoHeader,
                          @Nullable String sessionCookie) {
}
