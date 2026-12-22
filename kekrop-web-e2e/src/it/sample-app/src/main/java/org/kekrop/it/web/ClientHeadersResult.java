package org.kekrop.it.web;

import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** The response body of {@code GET /client-headers}: the three header members exactly as bound. */
public record ClientHeadersResult(@Nullable String acceptLanguage, @NotNull List<String> acceptLanguageItems,
                                  @NotNull String userAgent) {
}
