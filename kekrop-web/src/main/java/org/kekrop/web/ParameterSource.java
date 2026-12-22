package org.kekrop.web;

import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Where a bound request value comes from — the typed value behind the {@code in} member of a
 * {@link KekropViolation} (the naming follows OpenAPI's
 * parameter {@code in}).
 *
 * <p>Only the three sources whose values are reported through a validation problem are modelled: a
 * path value that cannot be converted answers {@code 404} with no hint (point 7), and the {@code @Body}
 * is out of scope (point 1), so neither has a constant here.
 */
public enum ParameterSource {

    /** A value bound from the URL query string. */
    QUERY,

    /** A value bound from a request header. */
    HEADER,

    /** A value bound from a request cookie. */
    COOKIE;

    /**
     * The lowercase name this source is written under in a response body ({@code query},
     * {@code header}, {@code cookie}).
     *
     * @return the wire name, never {@code null}
     */
    public @NotNull String wireName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Resolves a wire name back to its source — the inverse of {@link #wireName()}. Matching is exact
     * and case-sensitive, and an unknown name yields {@code null} rather than an exception, so a
     * caller reading a body it did not write decides for itself how to treat an unrecognised source.
     *
     * @param wireName the lowercase wire name, e.g. {@code "query"}, never {@code null}
     * @return the matching source, or {@code null} when {@code wireName} names none
     */
    public static @Nullable ParameterSource fromWireName(@NotNull String wireName) {
        for (ParameterSource source : values()) {
            if (source.wireName().equals(wireName)) {
                return source;
            }
        }
        return null;
    }
}
