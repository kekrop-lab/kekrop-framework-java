package org.kekrop.web.core.route;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A pure-logic runtime address table for the socket half: given a connect path, selects the {@code
 * @Socket} handler that owns it, together with the resolved (canonical) address and the path-variable
 * bindings that selection already computed. Deliberately
 * generic over the handler type {@code H} and free of any Jetty or annotation type — the same "pure
 * logic, adapter is a separate concern" split {@link RouteTable} already draws for the HTTP route
 * table, and the Jetty adapter (this module's {@code server} package) and the annotation-driven table
 * builder ({@code kekrop-web-handler}) are both callers, never a dependency this class carries.
 *
 * <p>Reuses {@link PathSegments}'s own normalization and whole-segment template rules — the identical
 * "leading/trailing slash optional, doubled slashes collapsed, a template occupies a whole segment"
 * rules the HTTP route table already applies, so a connect address and an
 * HTTP path are matched by one set of rules, never a duplicated copy ({@code WEB-CORE-ROUTE-11}).
 *
 * <p><strong>Deliberately narrower than {@link RouteTable}: no verb dimension.</strong> A socket address
 * carries no verb, so each node holds at most one registered handler, never a per-verb map — see {@link
 * SocketMatch} for the resulting, simpler outcome shape.
 * @param <H> the handler type; this class never invokes it, only stores and selects it.
 */
public final class SocketAddressTable<H> {

    private final Node<H> root;

    private SocketAddressTable(@NotNull Node<H> root) {
        this.root = root;
    }

    /**
     * Starts building a new, empty socket address table.
     *
     * @param <H> the handler type the table stores
     * @return a new, empty builder, never {@code null}
     */
    public static <H> @NotNull Builder<H> builder() {
        return new Builder<>();
    }

    /**
     * Selects the outcome for {@code path}, applying the same path normalization {@link RouteTable}
     * applies (leading/trailing slash optional, doubled slashes collapsed, case-sensitive).
     *
     * @param path the connect path, never {@code null}
     * @return {@link SocketMatch.Matched} when an address matches, otherwise {@link SocketMatch.NotFound};
     *         never {@code null}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public @NotNull SocketMatch<H> match(@NotNull String path) {
        Objects.requireNonNull(path, "path must not be null");
        List<String> segments = PathSegments.normalize(path);
        MatchResult<H> result = find(root, segments, 0, List.of());
        if (result == null) {
            return new SocketMatch.NotFound<>();
        }
        SocketEntry<H> entry = result.entry();
        Map<String, String> pathVariables = bind(entry.templateNames(), result.capturedValues());
        return new SocketMatch.Matched<>(
                entry.handler(), canonicalAddress(segments), pathVariables);
    }

    /**
     * The canonical form of {@code path} — the same value {@link #match(String)} reports as {@link
     * SocketMatch.Matched#address()} for the identical requested path, independent of whether a handler
     * is actually registered for it. This is what {@code KekropWeb.address(...)} canonicalizes
     * its own argument through, so an out-of-band send and a connection registered via {@link
     * #match(String)} always agree on the same registry key for the same logical address.
     *
     * @param path the path to canonicalize, never {@code null}
     * @return the canonical address ({@code "/"} for an empty path), never {@code null}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public static @NotNull String canonicalAddress(@NotNull String path) {
        return canonicalAddress(
                PathSegments.normalize(Objects.requireNonNull(path, "path must not be null")));
    }

    private static @NotNull String canonicalAddress(@NotNull List<String> segments) {
        return segments.isEmpty() ? "/" : "/" + String.join("/", segments);
    }

    /**
     * Walks {@code node} down {@code segments}, preferring a literal child over the template child at
     * every level and falling back to the template child only once the literal branch is proven to lead
     * nowhere — see {@link RouteTable}'s own {@code find} for the identical algorithm this mirrors.
     */
    private static <H> @Nullable MatchResult<H> find(
            @NotNull Node<H> node,
            @NotNull List<String> segments,
            int index,
            @NotNull List<String> captured) {
        if (index == segments.size()) {
            SocketEntry<H> entry = node.entry;
            return entry == null ? null : new MatchResult<>(entry, captured);
        }
        String segment = segments.get(index);
        Node<H> literalChild = node.literalChildren.get(segment);
        if (literalChild != null) {
            MatchResult<H> viaLiteral = find(literalChild, segments, index + 1, captured);
            if (viaLiteral != null) {
                return viaLiteral;
            }
        }
        if (node.templateChild != null) {
            List<String> withCapture = new ArrayList<>(captured);
            withCapture.add(segment);
            return find(node.templateChild, segments, index + 1, withCapture);
        }
        return null;
    }

    /**
     * Zips a matched entry's own template placeholder names with the raw values captured while walking
     * the same path, in order — see {@link RouteTable}'s own {@code bind} for the identical shape.
     */
    private static @NotNull Map<String, String> bind(
            @NotNull List<String> names, @NotNull List<String> values) {
        if (names.isEmpty()) {
            return Map.of();
        }
        Map<String, String> bindings = new LinkedHashMap<>(names.size());
        for (int i = 0; i < names.size(); i++) {
            bindings.put(names.get(i), values.get(i));
        }
        return Collections.unmodifiableMap(bindings);
    }

    /**
     * The entry a connect path matched, plus the raw segment values it captured at each template
     * position walked to reach it, in order.
     */
    private record MatchResult<H>(
            @NotNull SocketEntry<H> entry, @NotNull List<String> capturedValues) {}

    /**
     * One node of the registered-address tree: a literal child per exact next segment, at most one
     * template child (a template occupies the whole segment, exactly like {@link RouteTable}'s own
     * node), and the single handler registered exactly at this path, or {@code null} if this node exists
     * only as an intermediate segment on the way to a deeper registration.
     */
    private static final class Node<H> {
        final Map<String, Node<H>> literalChildren = new HashMap<>();
        @Nullable Node<H> templateChild;
        @Nullable SocketEntry<H> entry;
    }

    /**
     * One registered address's handler and the template placeholder names its pattern declared, in path
     * order (read back as the keys of {@link SocketMatch.Matched#pathVariables()}).
     */
    private record SocketEntry<H>(@NotNull H handler, @NotNull List<String> templateNames) {}

    /**
     * Builds a {@link SocketAddressTable}. Not thread-safe, and not reusable after {@link #build()} —
     * the same shape every other builder in this framework already follows.
     *
     * @param <H> the handler type the resulting table will select.
     */
    public static final class Builder<H> {

        private final Node<H> root = new Node<>();

        private Builder() {}

        /**
         * Registers {@code handler} for {@code pathPattern}.
         *
         * @param pathPattern the address, with optional {@code {name}} template segments, never
         *                    {@code null}
         * @param handler     the handler to store, never {@code null}
         * @return this builder, never {@code null}
         * @throws DuplicateSocketAddressException if this (normalized) address was already
         *                                          registered, a template segment matching a template
         *                                          segment whatever its placeholder name — the
         *                                          runtime's own last line of defense,
         *                                          not a substitute for whatever build-time duplicate
         *                                          check {@code kekrop-web-handler} performs
         *                                          while reading {@code @Socket} annotations.
         * @throws DuplicatePathVariableException  if {@code pathPattern} names the same template
         *                                          placeholder twice (e.g. {@code /a/{id}/b/{id}}) — see
         *                                          that exception's own Javadoc for why this is rejected
         *                                          rather than silently resolved one way or the other.
         * @throws NullPointerException           if {@code pathPattern} or {@code handler} is {@code null}
         */
        public @NotNull Builder<H> address(@NotNull String pathPattern, @NotNull H handler) {
            Objects.requireNonNull(pathPattern, "pathPattern must not be null");
            Objects.requireNonNull(handler, "handler must not be null");
            Node<H> node = root;
            List<String> templateNames = new ArrayList<>();
            Set<String> seenNames = new HashSet<>();
            for (String segment : PathSegments.normalize(pathPattern)) {
                if (PathSegments.isTemplate(segment)) {
                    String name = PathSegments.templateName(segment);
                    if (!seenNames.add(name)) {
                        throw new DuplicatePathVariableException(pathPattern, name);
                    }
                    templateNames.add(name);
                    if (node.templateChild == null) {
                        node.templateChild = new Node<>();
                    }
                    node = node.templateChild;
                } else {
                    node = node.literalChildren.computeIfAbsent(segment, ignored -> new Node<>());
                }
            }
            if (node.entry != null) {
                throw new DuplicateSocketAddressException(pathPattern);
            }
            node.entry = new SocketEntry<>(handler, List.copyOf(templateNames));
            return this;
        }

        /**
         * Finishes the table. The builder is not reusable afterward.
         *
         * @return the finished table, never {@code null}
         */
        public @NotNull SocketAddressTable<H> build() {
            return new SocketAddressTable<>(root);
        }
    }
}
