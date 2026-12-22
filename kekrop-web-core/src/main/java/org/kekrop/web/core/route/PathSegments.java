package org.kekrop.web.core.route;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Path normalization and the whole-segment template test — shared by {@link RouteTable.Builder}
 * (registering a path) and {@link RouteTable} (matching a request path against it).
 *
 * <p>Normalization rules: a leading and a trailing slash are both
 * optional, doubled slashes collapse, and a trailing slash is never significant. Paths stay
 * case-sensitive — nothing here ever changes a segment's case. Splitting on {@code '/'} and dropping
 * every empty piece implements all three rules at once: a leading slash produces a leading empty piece,
 * a trailing one a trailing empty piece, and a doubled slash an empty piece in the middle — all three
 * shapes disappear the same way.
 */
final class PathSegments {

    private PathSegments() {}

    /**
     * Splits {@code path} into its normalized segments, in order, with no empty segment surviving.
     * The root path ({@code ""} or {@code "/"}, however many slashes) normalizes to an empty list.
     */
    static @NotNull List<String> normalize(@NotNull String path) {
        Objects.requireNonNull(path, "path must not be null");
        String[] rawSegments = path.split("/");
        List<String> segments = new ArrayList<>(rawSegments.length);
        for (String segment : rawSegments) {
            if (!segment.isEmpty()) {
                segments.add(segment);
            }
        }
        return List.copyOf(segments);
    }

    /**
     * Whether a single (already-split) segment is a template placeholder occupying the WHOLE segment —
     * {@code "{name}"}, never a regex and never a wildcard. A segment must
     * carry a non-empty name between the braces to count; a bare {@code "{}"} is treated as an ordinary
     * literal segment instead of a template with no name.
     */
    static boolean isTemplate(@NotNull String segment) {
        Objects.requireNonNull(segment, "segment must not be null");
        return segment.length() >= 3
                && segment.charAt(0) == '{'
                && segment.charAt(segment.length() - 1) == '}';
    }

    /**
     * The placeholder name of a template segment — the text between its braces. Callers must have
     * already checked {@link #isTemplate(String)}; this method does not re-check the shape.
     */
    static @NotNull String templateName(@NotNull String segment) {
        Objects.requireNonNull(segment, "segment must not be null");
        return segment.substring(1, segment.length() - 1);
    }
}
