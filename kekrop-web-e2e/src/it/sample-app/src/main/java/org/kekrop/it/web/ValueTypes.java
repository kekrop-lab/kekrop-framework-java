package org.kekrop.it.web;

import java.net.URI;
import java.util.Currency;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

import org.jetbrains.annotations.NotNull;

/** The body and socket message of the JDK value types the mapper reads from text. */
public record ValueTypes(@NotNull UUID id, @NotNull URI link, @NotNull Locale locale, @NotNull Currency currency,
                         @NotNull Date since) {

    /** The bound values as one text, so that a test sees what reached the handler. */
    public @NotNull String describe() {
        return id + "|" + link + "|" + locale + "|" + currency + "|" + since.getTime();
    }
}
