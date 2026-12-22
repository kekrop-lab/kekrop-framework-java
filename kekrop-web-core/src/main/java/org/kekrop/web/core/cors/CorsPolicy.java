package org.kekrop.web.core.cors;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.route.HttpVerb;

/**
 * The runtime CORS decision engine ({@code WEB-CORE-CORS-1}): given the inbound
 * {@code Origin} header and the requested path's own registered verbs, decides which
 * {@code Access-Control-*} response headers to send — never which requests to allow or refuse. That
 * decision belongs to the browser, client-side, per the CORS specification; this class only decides
 * what to tell it. Pure logic, no Jetty type anywhere, the same "pure logic, adapter is a separate
 * concern" split {@link org.kekrop.web.core.route.RouteTable}'s own Javadoc already draws for the route
 * table.
 *
 * <p><b>Only origins, credentials, max-age and exposed response headers are configured by hand</b>
 * ({@link KekropWebConfig}). The
 * allowed verbs are supplied per call by the caller, always derived from
 * {@link org.kekrop.web.core.route.RouteTable#allowedVerbsForPath(String)} — this class never stores or
 * guesses at them — and the allowed headers are the aggregate {@code declaredHeaderNames()} every
 * discovered {@link org.kekrop.web.core.server.KekropWebRouteRegistrar} contributed at server-prepare
 * time (derived from the declared {@code @HeaderGroup} interfaces). This is what makes the classic
 * "added a header in code, forgot to update the CORS config" desync impossible by construction — nobody
 * hand-maintains either list.
 *
 * <p><b>Origin matching is exact-string, never a dynamic echo.</b> {@link #corsHeaders(String)} and
 * {@link #preflightHeaders(String, Set)} return a real {@code Access-Control-Allow-Origin} value only
 * when the inbound {@code Origin} exactly equals an entry already present in
 * {@link KekropWebConfig#corsAllowedOrigins()}, or when that list contains the literal
 * {@value KekropWebConfig#WILDCARD_ORIGIN} token, in which case the wildcard token itself is returned —
 * <b>never</b> the request's own {@code Origin} value echoed back as a substitute for the wildcard: an
 * unconditional echo would work for every client and amount to letting any site call the API with the
 * user's cookies. An origin absent from both is refused outright: every method below
 * returns an empty map for it, so the caller attaches no CORS header at all and the browser's own
 * same-origin policy blocks the read — everything is forbidden by default (an empty
 * {@link KekropWebConfig#corsAllowedOrigins()}, its own default, refuses every origin).
 *
 * <p><b>{@code Vary: Origin}</b> is added whenever a real (non-wildcard) origin value is echoed, so a
 * cache sitting in front of this server never serves one origin's own CORS headers to another — omitted
 * for the static {@code *} value, which is identical for every origin and needs no such warning.
 */
public final class CorsPolicy {

    static final @NotNull String HEADER_ALLOW_ORIGIN = "Access-Control-Allow-Origin";
    static final @NotNull String HEADER_ALLOW_CREDENTIALS = "Access-Control-Allow-Credentials";
    static final @NotNull String HEADER_ALLOW_METHODS = "Access-Control-Allow-Methods";
    static final @NotNull String HEADER_ALLOW_HEADERS = "Access-Control-Allow-Headers";
    static final @NotNull String HEADER_EXPOSE_HEADERS = "Access-Control-Expose-Headers";
    static final @NotNull String HEADER_MAX_AGE = "Access-Control-Max-Age";
    static final @NotNull String HEADER_VARY = "Vary";

    private final @NotNull KekropWebConfig config;
    private final @NotNull Set<String> declaredHeaderNames;

    /**
     * Creates the policy over a configuration and the aggregate declared header names.
     *
     * @param config              this runtime's configuration — the hand-configured origins, credentials
     *                            flag, max-age and exposed headers, never {@code null}
     * @param declaredHeaderNames the aggregate header names every discovered
     *                            {@link org.kekrop.web.core.server.KekropWebRouteRegistrar} declared,
     *                            defensively copied, never {@code null}; may be empty
     * @throws NullPointerException if {@code config} or {@code declaredHeaderNames} is {@code null}
     */
    public CorsPolicy(@NotNull KekropWebConfig config, @NotNull Set<String> declaredHeaderNames) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.declaredHeaderNames =
                Set.copyOf(
                        Objects.requireNonNull(
                                declaredHeaderNames, "declaredHeaderNames must not be null"));
    }

    /**
     * The {@code Access-Control-*} headers to attach to an ORDINARY (non-preflight) response —
     * {@code Access-Control-Allow-Origin}, plus {@code Access-Control-Allow-Credentials} when
     * {@link KekropWebConfig#corsAllowCredentials()}, plus {@code Vary: Origin} when the allowed value is
     * not the static wildcard, plus {@code Access-Control-Expose-Headers} when
     * {@link KekropWebConfig#corsExposedHeaders()} is non-empty — or an empty map when {@code origin} is
     * not allowed at all.
     *
     * @param origin the inbound request's {@code Origin} header value, never {@code null}
     * @return an immutable, possibly empty map of header name to value, never {@code null}
     * @throws NullPointerException if {@code origin} is {@code null}
     */
    public @NotNull Map<String, String> corsHeaders(@NotNull String origin) {
        Objects.requireNonNull(origin, "origin must not be null");
        String allowOriginValue = allowOriginValue(origin);
        if (allowOriginValue == null) {
            return Map.of();
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(HEADER_ALLOW_ORIGIN, allowOriginValue);
        if (config.corsAllowCredentials()) {
            headers.put(HEADER_ALLOW_CREDENTIALS, "true");
        }
        if (!allowOriginValue.equals(KekropWebConfig.WILDCARD_ORIGIN)) {
            headers.put(HEADER_VARY, "Origin");
        }
        if (!config.corsExposedHeaders().isEmpty()) {
            headers.put(HEADER_EXPOSE_HEADERS, String.join(", ", config.corsExposedHeaders()));
        }
        return Map.copyOf(headers);
    }

    /**
     * The full {@code 204} preflight response's own headers — everything {@link #corsHeaders(String)}
     * returns except {@code Access-Control-Expose-Headers} (it governs what a script may read from the
     * actual response, and means nothing on the preflight answer), plus {@code Access-Control-Allow-Methods}
     * (from {@code allowedVerbs}, omitted when empty — no route at all is registered at the requested
     * path), {@code Access-Control-Allow-Headers} (this
     * runtime's own aggregate declared header set, omitted when empty) and
     * {@code Access-Control-Max-Age} — or an empty map when {@code origin} is not allowed at all, in
     * which case the caller still answers {@code 204} but with no CORS header at all, leaving the
     * browser's own enforcement to block the follow-up request.
     *
     * @param origin       the inbound preflight's {@code Origin} header value, never {@code null}
     * @param allowedVerbs the verbs registered at the requested path
     *                     ({@link org.kekrop.web.core.route.RouteTable#allowedVerbsForPath(String)}),
     *                     possibly empty, never {@code null}
     * @return an immutable, possibly empty map of header name to value, never {@code null}
     * @throws NullPointerException if {@code origin} or {@code allowedVerbs} is {@code null}
     */
    public @NotNull Map<String, String> preflightHeaders(
            @NotNull String origin, @NotNull Set<HttpVerb> allowedVerbs) {
        Objects.requireNonNull(origin, "origin must not be null");
        Objects.requireNonNull(allowedVerbs, "allowedVerbs must not be null");
        Map<String, String> headers = corsHeaders(origin);
        if (headers.isEmpty()) {
            return Map.of();
        }
        Map<String, String> full = new LinkedHashMap<>(headers);
        // Meaningful only on the actual response, never on the preflight answer (WEB-CORE-CORS-17).
        full.remove(HEADER_EXPOSE_HEADERS);
        if (!allowedVerbs.isEmpty()) {
            full.put(HEADER_ALLOW_METHODS, joinSorted(verbNames(allowedVerbs)));
        }
        if (!declaredHeaderNames.isEmpty()) {
            full.put(HEADER_ALLOW_HEADERS, joinSorted(declaredHeaderNames));
        }
        full.put(HEADER_MAX_AGE, String.valueOf(config.corsMaxAgeSeconds()));
        return Map.copyOf(full);
    }

    /**
     * The {@code Access-Control-Allow-Origin} value for {@code origin}, or {@code null} when it is not
     * allowed at all — see the class Javadoc for the exact-match-or-wildcard rule and why an unconditional
     * echo is deliberately not implemented.
     */
    private @Nullable String allowOriginValue(@NotNull String origin) {
        List<String> configuredOrigins = config.corsAllowedOrigins();
        if (configuredOrigins.contains(KekropWebConfig.WILDCARD_ORIGIN)) {
            return KekropWebConfig.WILDCARD_ORIGIN;
        }
        return configuredOrigins.contains(origin) ? origin : null;
    }

    private static @NotNull Set<String> verbNames(@NotNull Set<HttpVerb> verbs) {
        Set<String> names = new TreeSet<>();
        for (HttpVerb verb : verbs) {
            names.add(verb.name());
        }
        return names;
    }

    private static @NotNull String joinSorted(@NotNull Set<String> values) {
        return String.join(", ", new TreeSet<>(values));
    }
}
