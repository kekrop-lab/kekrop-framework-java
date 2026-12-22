package org.kekrop.database;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Builds SQL {@code LIKE} patterns from raw user text, for {@link KekropCondition.Field#like} and
 * {@link KekropCondition.Field#likeIgnoreCase}: {@link #escape} makes the text match literally,
 * {@link #contains} makes a substring pattern ({@code DATABASE-PATTERN-1}, {@code DATABASE-PATTERN-2}).
 * Why the backslash is the escape character: {@code DATABASE-POSTGRES-WHERE-17}.
 *
 * <p>Stateless and thread-safe; both methods are pure functions that never modify their argument.
 */
public final class LikePattern {

    private LikePattern() {}

    /**
     * Returns {@code raw} with every {@code \}, {@code %} and {@code _} prefixed by {@code \}, so the
     * result matches {@code raw} literally when used as a pattern. An empty {@code raw} gives an empty
     * result.
     *
     * @param raw the raw text; must not be {@code null}
     * @return the escaped text, never {@code null}
     * @throws KekropDatabaseException if {@code raw} is {@code null} ({@code DATABASE-PATTERN-3}); no
     *                                 empty string is substituted
     */
    public static @NotNull String escape(@Nullable String raw) {
        if (raw == null) {
            throw new KekropDatabaseException(
                    "LikePattern.escape(null) is not allowed — the raw text must not be null "
                            + "(DATABASE-PATTERN-3).");
        }
        StringBuilder out = new StringBuilder(raw.length() + 4);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\\' || c == '%' || c == '_') {
                out.append('\\');
            }
            out.append(c);
        }
        return out.toString();
    }

    /**
     * Returns {@code %} + {@link #escape(String) escape(raw)} + {@code %}: a pattern matching any text
     * that contains {@code raw} literally. An empty {@code raw} gives {@code %%}, which matches every
     * non-null value.
     *
     * @param raw the raw text; must not be {@code null}
     * @return the "contains" pattern, never {@code null}
     * @throws KekropDatabaseException if {@code raw} is {@code null} ({@code DATABASE-PATTERN-3})
     */
    public static @NotNull String contains(@Nullable String raw) {
        if (raw == null) {
            throw new KekropDatabaseException(
                    "LikePattern.contains(null) is not allowed — the raw text must not be null "
                            + "(DATABASE-PATTERN-3).");
        }
        return "%" + escape(raw) + "%";
    }
}
