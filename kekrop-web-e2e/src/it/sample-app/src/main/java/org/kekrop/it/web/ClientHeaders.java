package org.kekrop.it.web;

import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.Header;
import org.kekrop.web.HeaderGroup;

/**
 * Header group of {@link ClientHeadersController}: reads the same comma-separated
 * {@code Accept-Language} header once as a whole {@code String} and once as a {@code List}, and a
 * {@code User-Agent} that itself contains a comma as a whole {@code String}.
 */
@HeaderGroup
public interface ClientHeaders {

    @Header("Accept-Language")
    @Nullable String acceptLanguage();

    @Header("Accept-Language")
    @NotNull List<String> acceptLanguageItems();

    @Header("User-Agent")
    @NotNull String userAgent();
}
