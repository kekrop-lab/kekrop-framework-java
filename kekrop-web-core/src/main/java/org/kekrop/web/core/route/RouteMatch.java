package org.kekrop.web.core.route;

import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The outcome of {@link RouteTable#match(String, HttpVerb)} — exactly one of four shapes, never a
 * fifth: a handler was selected, {@code OPTIONS} was answered directly from the table, the path
 * matched but the verb did not ({@code 405}), or nothing matched at all ({@code 404}). Modelled as a
 * sealed interface rather than a status code plus a nullable handler so that a caller cannot forget
 * to check which case it received — the compiler's exhaustiveness check on a {@code switch} over this
 * type does that instead.
 *
 * @param <H> the handler type the {@link RouteTable} was built with; this module never constrains it,
 *            since selection never needs to invoke a handler, only choose one.
 */
public sealed interface RouteMatch<H> {

    /**
     * A handler was selected for this path and verb.
     *
     * @param handler       the registered handler to invoke.
     * @param bodyDropped   {@code true} only when this is the automatic {@code HEAD} route serving a
     *                      {@code GET} handler — the caller must invoke
     *                      {@code handler} exactly as it would for the {@code GET} request and then
     *                      discard the response body before writing it out. {@code false} for every
     *                      other case, including a consumer's own explicit {@code @Head} handler, which
     *                      is invoked as-is and is fully responsible for its own response.
     * @param pathVariables the matched template placeholder name to matched (raw, unparsed) segment
     *                      value, for every template segment the winning route declares, in the order
     *                      those segments appear in the path — an empty map for a route with no
     *                      templates. The automatic {@code HEAD}-from-{@code GET} case carries exactly
     *                      the same bindings the underlying {@code GET} route would have produced, since
     *                      it is the same registered route matched by the same request path. Always
     *                      immutable.
     * @param maxBodySizeBytes the per-route request-body size cap this route was registered with, or
     *                      {@code null} when none was given — a {@code null} means the caller (the Jetty
     *                      adapter) falls back to {@code KekropWebConfig#maxBodySizeBytes()}. Never
     *                      applies to a multipart body, which is governed by its own, independently
     *                      configured upload limits instead. The automatic {@code HEAD}-from-{@code GET}
     *                      route carries the same value the underlying {@code GET} route was registered
     *                      with.
     * @param routeTemplate the exact {@code pathPattern} string this route was registered with (e.g.
     *                      {@code "/user/{id}"}), never the concrete request path — the bounded-cardinality
     *                      tag value {@code org.kekrop.web.core.server.RequestDispatchHandler} reports the
     *                      {@code http.server.requests} metric's {@code route} tag under. The automatic
     *                      {@code HEAD}-from-{@code GET} route carries the same template the underlying
     *                      {@code GET} route was registered with.
     */
    record Handled<H>(
            @NotNull H handler,
            boolean bodyDropped,
            @NotNull Map<String, String> pathVariables,
            @Nullable Long maxBodySizeBytes,
            @NotNull String routeTemplate)
            implements RouteMatch<H> {}

    /**
     * The path matched and no consumer handler was registered for {@code OPTIONS} on it — the table
     * answers directly, generating the {@code OPTIONS} response from the route table. The caller responds with an {@code Allow} header naming {@link #allowedVerbs()} and no
     * body.
     */
    record OptionsHandled<H>(@NotNull Set<HttpVerb> allowedVerbs) implements RouteMatch<H> {}

    /**
     * The path matched but no handler (explicit or automatic) exists for the requested verb — a
     * {@code 405}, never a {@code 404}. The caller responds with an
     * {@code Allow} header naming {@link #allowedVerbs()}.
     */
    record MethodNotAllowed<H>(@NotNull Set<HttpVerb> allowedVerbs) implements RouteMatch<H> {}

    /**
     * No registered path matches at all — a {@code 404}.
     */
    record NotFound<H>() implements RouteMatch<H> {}
}
