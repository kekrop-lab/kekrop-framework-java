package org.kekrop.web.core.route;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.core.KekropWebCoreException;

/**
 * A pure-logic runtime route table: given a path and a verb, selects the handler that should serve it,
 * together with the path-variable bindings that selection already computed. Deliberately generic
 * over the handler type {@code H} and free of any HTTP server or
 * annotation type — the Jetty adapter and the annotation-driven table builder
 * ({@code kekrop-web-handler}) are both callers of this class, never a dependency it carries.
 *
 * <p>Selection precedence: a concrete segment always beats a template segment at the same position,
 * a template occupies a whole segment (no regexes, no wildcards), {@code OPTIONS} is answered from the
 * table unless a consumer registered its own handler for it, and {@code HEAD} is served from the
 * {@code GET} handler with the body dropped unless a consumer registered its own {@code HEAD} handler.
 * A path that matches but carries no handler for the requested verb is a {@code 405}, never a
 * {@code 404}; a path that matches nothing at all is a {@code 404}.
 *
 * <p><strong>Path-variable bindings are returned by this class, not re-derived by a caller.</strong>
 * Matching already walks the request path segment by segment, so this is the one place that knows,
 * for a given request, which raw segment belongs to which template placeholder name — a generated
 * dispatcher or a generated path-group implementation re-splitting the path
 * itself would have to reimplement this class's own normalization rules (leading/trailing slash,
 * doubled slashes, case sensitivity) a second time. See {@link RouteMatch.Handled#pathVariables()}.
 *
 * @param <H> the handler type; this class never invokes it, only stores and selects it.
 */
public final class RouteTable<H> {

    private final Node<H> root;

    private RouteTable(@NotNull Node<H> root) {
        this.root = root;
    }

    /**
     * Starts building a new, empty route table.
     *
     * @param <H> the handler type the table stores
     * @return a new, empty builder, never {@code null}
     */
    public static <H> @NotNull Builder<H> builder() {
        return new Builder<>();
    }

    /**
     * Selects the outcome for {@code path} and {@code verb}, applying path normalization first
     * (leading/trailing slash optional, doubled slashes collapsed, case-sensitive).
     *
     * @param path the request path, never {@code null}
     * @param verb the request verb, never {@code null}
     * @return the {@link RouteMatch} outcome, never {@code null}: {@link RouteMatch.Handled} for a
     *         registered path and verb, {@link RouteMatch.OptionsHandled} for an {@code OPTIONS} request
     *         at a path with no explicit {@code OPTIONS} route, {@link RouteMatch.MethodNotAllowed} when
     *         the path exists without that verb, {@link RouteMatch.NotFound} otherwise
     * @throws NullPointerException if {@code path} or {@code verb} is {@code null}
     */
    public @NotNull RouteMatch<H> match(@NotNull String path, @NotNull HttpVerb verb) {
        Objects.requireNonNull(path, "path must not be null");
        Objects.requireNonNull(verb, "verb must not be null");
        MatchResult<H> result = find(root, PathSegments.normalize(path), 0, List.of());
        if (result == null) {
            return new RouteMatch.NotFound<>();
        }
        Node<H> node = result.node();
        RouteEntry<H> entry = node.entries.get(verb);
        if (entry != null) {
            Map<String, String> pathVariables =
                    bind(entry.templateNames(), result.capturedValues());
            return new RouteMatch.Handled<>(
                    entry.handler(),
                    entry.synthetic(),
                    pathVariables,
                    entry.maxBodySizeBytes(),
                    entry.routeTemplate());
        }
        Set<HttpVerb> allowedVerbs = Set.copyOf(node.entries.keySet());
        if (verb == HttpVerb.OPTIONS) {
            return new RouteMatch.OptionsHandled<>(allowedVerbs);
        }
        return new RouteMatch.MethodNotAllowed<>(allowedVerbs);
    }

    /**
     * The full set of verbs registered at {@code path}, regardless of whether a consumer registered its
     * own explicit {@code OPTIONS} handler for it (the CORS preflight mechanism's own need) —
     * {@link #match(String, HttpVerb)} cannot answer this on its own, since matching {@code OPTIONS}
     * itself returns that consumer's own {@link RouteMatch.Handled} in that case, not the allowed-verbs
     * set {@link RouteMatch.OptionsHandled}/{@link RouteMatch.MethodNotAllowed} otherwise carry. A CORS
     * preflight is answered directly, ahead of routing (never through a consumer's own {@code OPTIONS}
     * handler — see {@code WEB-CORE-ROUTE-9}), and still needs to know which verbs the
     * browser's own follow-up request could use, independently of whichever verb the preflight itself
     * named.
     *
     * @param path the request path, normalized the same way {@link #match(String, HttpVerb)} normalizes
     *             it, never {@code null}
     * @return an immutable set of every verb registered at {@code path}, empty when no route at all is
     *         registered there, never {@code null}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public @NotNull Set<HttpVerb> allowedVerbsForPath(@NotNull String path) {
        Objects.requireNonNull(path, "path must not be null");
        MatchResult<H> result = find(root, PathSegments.normalize(path), 0, List.of());
        return result == null ? Set.of() : Set.copyOf(result.node().entries.keySet());
    }

    /**
     * Walks {@code node} down {@code segments}, preferring a literal child over the template child at
     * every level and falling back to the template child only once the literal branch is proven to
     * lead nowhere — this is what makes a concrete segment beat a template one, including several
     * levels down, without the caller ever comparing the two branches by hand. {@code captured} carries
     * the raw segment value matched against each template position walked so far, in order; a new list
     * is created only when a template branch is actually taken, so a failed, backtracked literal
     * attempt never pollutes it.
     */
    private static <H> @Nullable MatchResult<H> find(
            @NotNull Node<H> node,
            @NotNull List<String> segments,
            int index,
            @NotNull List<String> captured) {
        if (index == segments.size()) {
            return node.entries.isEmpty() ? null : new MatchResult<>(node, captured);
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
     * the same path, in order — always exactly the same length, since both come from the identical
     * sequence of template positions on the one route this entry was registered under.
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
     * The leaf node a request path matched, plus the raw segment values it captured at each template
     * position walked to reach it, in order.
     */
    private record MatchResult<H>(@NotNull Node<H> node, @NotNull List<String> capturedValues) {}

    /**
     * One node of the registered-path tree: a literal child per exact next segment, at most one
     * template child (since a template occupies the whole segment, two different placeholder names at
     * the same position are the same structural slot — the winning route's own registered name is what
     * {@link #match(String, HttpVerb)} reports, via {@link RouteEntry#templateNames()}), and the
     * per-verb handlers registered exactly at this path.
     */
    private static final class Node<H> {
        final Map<String, Node<H>> literalChildren = new HashMap<>();
        @Nullable Node<H> templateChild;
        final Map<HttpVerb, RouteEntry<H>> entries = new EnumMap<>(HttpVerb.class);
    }

    /**
     * One registered verb's handler, whether it was synthesized by {@link Builder#build()} rather than
     * registered explicitly (currently only ever {@code true} for the automatic {@code HEAD} entry
     * delegating to {@code GET}, read back as {@link RouteMatch.Handled#bodyDropped()}), the
     * template placeholder names this specific route pattern declared, in path order (read back as the
     * keys of {@link RouteMatch.Handled#pathVariables()}), the per-route request-body size cap this
     * route was registered with, if any (read back as
     * {@link RouteMatch.Handled#maxBodySizeBytes()}), and the exact registered {@code pathPattern} string
     * (read back as {@link RouteMatch.Handled#routeTemplate()}, the bounded
     * {@code route} metric tag value).
     */
    private record RouteEntry<H>(
            @NotNull H handler,
            boolean synthetic,
            @NotNull List<String> templateNames,
            @Nullable Long maxBodySizeBytes,
            @NotNull String routeTemplate) {}

    /**
     * Builds a {@link RouteTable}. Not thread-safe, and not reusable after {@link #build()} — the same
     * shape every other builder in this framework already follows.
     *
     * @param <H> the handler type the resulting table will select.
     */
    public static final class Builder<H> {

        private final Node<H> root = new Node<>();

        private Builder() {}

        /**
         * Registers {@code handler} for {@code pathPattern} and {@code verb}, with no per-route
         * request-body size cap — equivalent to {@link #route(String, HttpVerb, Object, Long)} with a
         * {@code null} last argument.
         *
         * @param pathPattern the path, with optional {@code {name}} template segments, never {@code null}
         * @param verb        the verb, never {@code null}
         * @param handler     the handler to store, never {@code null}
         * @return this builder, never {@code null}
         *
         * @throws DuplicateRouteException       if this (normalized) path and verb were already
         *                                        registered, a template segment matching a template
         *                                        segment whatever its placeholder name — the runtime's
         *                                        own last line of defense;
         *                                        see that exception's own Javadoc for why this is not a
         *                                        substitute for the build-time duplicate check.
         * @throws DuplicatePathVariableException if {@code pathPattern} names the same template
         *                                         placeholder twice (e.g. {@code /a/{id}/b/{id}}) — see
         *                                         that exception's own Javadoc for why this is rejected
         *                                         rather than silently resolved one way or the other.
         * @throws NullPointerException          if {@code pathPattern}, {@code verb} or {@code handler} is {@code null}
         */
        public @NotNull Builder<H> route(
                @NotNull String pathPattern, @NotNull HttpVerb verb, @NotNull H handler) {
            return route(pathPattern, verb, handler, null);
        }

        /**
         * Registers {@code handler} for {@code pathPattern} and {@code verb}, optionally with its own
         * request-body size cap — used by the per-route
         * {@code @MaxBodySize} handler, which overrides the server's own configured default for
         * this one route. Never applies to a multipart body, which is governed by its own,
         * independently configured upload limits instead (the Jetty adapter is the one that
         * reads this value and applies that carve-out — this table only stores and returns it, being
         * generic over the handler type and never invoking it; deliberately no dependency on the
         * configuration type here, per WEB-CORE-ROUTE-10 for this package).
         *
         * @param pathPattern      the path, with optional {@code {name}} template segments, never
         *                         {@code null}
         * @param verb             the verb, never {@code null}
         * @param handler          the handler to store, never {@code null}
         * @param maxBodySizeBytes the per-route cap, in bytes, or {@code null} to fall back to the
         *                         server's own configured default
         * @return this builder, never {@code null}
         * @throws DuplicateRouteException       if this (normalized) path and verb were already
         *                                        registered, a template segment matching a template
         *                                        segment whatever its placeholder name — the runtime's
         *                                        own last line of defense;
         *                                        see that exception's own Javadoc for why this is not a
         *                                        substitute for the build-time duplicate check.
         * @throws DuplicatePathVariableException if {@code pathPattern} names the same template
         *                                         placeholder twice (e.g. {@code /a/{id}/b/{id}}) — see
         *                                         that exception's own Javadoc for why this is rejected
         *                                         rather than silently resolved one way or the other.
         * @throws KekropWebCoreException         if {@code maxBodySizeBytes} is given and not strictly
         *                                         positive — a registration-time defect, the identical
         *                                         treatment a nonsense config value gets.
         * @throws NullPointerException          if {@code pathPattern}, {@code verb} or {@code handler} is {@code null}
         */
        public @NotNull Builder<H> route(
                @NotNull String pathPattern,
                @NotNull HttpVerb verb,
                @NotNull H handler,
                @Nullable Long maxBodySizeBytes) {
            Objects.requireNonNull(pathPattern, "pathPattern must not be null");
            Objects.requireNonNull(verb, "verb must not be null");
            Objects.requireNonNull(handler, "handler must not be null");
            if (maxBodySizeBytes != null && maxBodySizeBytes <= 0) {
                throw new KekropWebCoreException(
                        "RouteTable.Builder#route: maxBodySizeBytes must be strictly positive when given, got "
                                + maxBodySizeBytes
                                + ".");
            }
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
            if (node.entries.containsKey(verb)) {
                throw new DuplicateRouteException(pathPattern, verb);
            }
            node.entries.put(
                    verb,
                    new RouteEntry<>(
                            handler,
                            false,
                            List.copyOf(templateNames),
                            maxBodySizeBytes,
                            pathPattern));
            return this;
        }

        /**
         * Finishes the table: every path that registered a {@code GET} handler and no explicit
         * {@code HEAD} handler gains a synthetic {@code HEAD} entry delegating to that same
         * {@code GET} handler, carrying the identical path-variable names — a {@code HEAD} request
         * binds exactly what the {@code GET} route would have. The
         * builder is not reusable afterward.
         *
         * @return the finished, immutable table, never {@code null}
         */
        public @NotNull RouteTable<H> build() {
            addImplicitHead(root);
            return new RouteTable<>(root);
        }

        private static <H> void addImplicitHead(@NotNull Node<H> node) {
            RouteEntry<H> get = node.entries.get(HttpVerb.GET);
            if (get != null && !node.entries.containsKey(HttpVerb.HEAD)) {
                node.entries.put(
                        HttpVerb.HEAD,
                        new RouteEntry<>(
                                get.handler(),
                                true,
                                get.templateNames(),
                                get.maxBodySizeBytes(),
                                get.routeTemplate()));
            }
            for (Node<H> child : node.literalChildren.values()) {
                addImplicitHead(child);
            }
            if (node.templateChild != null) {
                addImplicitHead(node.templateChild);
            }
        }
    }
}
