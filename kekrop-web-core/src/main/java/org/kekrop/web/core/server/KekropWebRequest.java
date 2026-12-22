package org.kekrop.web.core.server;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.route.HttpVerb;

/**
 * The inbound half of {@link KekropWebHandler}'s contract: everything a generated dispatcher (or a
 * generated group-interface implementation) reads off one matched HTTP request, translated into
 * this module's own plain types — never a Jetty type.
 *
 * <p><b>Deliberately holds no Jetty type at all, not even privately.</b> {@link RequestDispatchHandler}
 * extracts every value below from the live Jetty {@code Request} <em>before</em> constructing this
 * class, so this type (and its test suite) never needs a running server, a mock, or a hand-written fake
 * of a multi-method Jetty interface to exercise — the same "pure logic, adapter is a separate concern"
 * split {@link org.kekrop.web.core.route.RouteTable}'s own Javadoc already draws for the route table
 * itself.
 *
 * <p><b>Header lookup is case-insensitive (HTTP §3.2), cookie and query lookup are exact-match.</b> A
 * cookie name (RFC 6265 §4.1.1) and a query parameter name (part of the URI) are both case-sensitive by
 * their own specifications; only an HTTP header name is not. {@link RequestDispatchHandler} normalizes
 * every header name to lower case before handing it to this class's package-private constructor, and
 * {@link #header(String)}/{@link #headers(String)} normalize their own {@code name} argument the same
 * way before looking it up.
 *
 * <p><b>{@link #config()} carries the {@link KekropWebConfig} the server that accepted THIS request was
 * actually configured with</b> — the reach generated dispatcher code needs to read a live,
 * operator-configured setting (most immediately the two multipart upload limits {@code
 * MultipartParser.parse} enforces) without a static, JVM-wide anchor: {@link RequestDispatchHandler}
 * already holds its own server's config as a field and already constructs every {@link KekropWebRequest}
 * a route handler ever sees, so the value simply rides along on the object generated code already has in
 * hand. See {@code WEB-CORE-REQUEST-10} for why this is carried on the request rather
 * than a static accessor, and why two coexisting servers each serving their own configured limits is
 * exactly the property that shape delivers.
 */
public final class KekropWebRequest {

    private final @NotNull HttpVerb verb;
    private final @NotNull String path;
    private final @NotNull String target;
    private final @NotNull Map<String, String> pathVariables;
    private final @NotNull Map<String, List<String>> queryParams;
    private final @NotNull Map<String, List<String>> lowerCaseHeaders;
    private final @NotNull Map<String, String> cookies;
    private final @NotNull InputStream body;
    private final @NotNull String remoteAddress;
    private final @NotNull KekropWebConfig config;
    private final @Nullable String scheme;

    KekropWebRequest(
            @NotNull HttpVerb verb,
            @NotNull String path,
            @NotNull String target,
            @NotNull Map<String, String> pathVariables,
            @NotNull Map<String, List<String>> queryParams,
            @NotNull Map<String, List<String>> lowerCaseHeaders,
            @NotNull Map<String, String> cookies,
            @NotNull InputStream body,
            @NotNull String remoteAddress,
            @NotNull KekropWebConfig config,
            @Nullable String scheme) {
        this.verb = Objects.requireNonNull(verb, "verb must not be null");
        this.path = Objects.requireNonNull(path, "path must not be null");
        this.target = Objects.requireNonNull(target, "target must not be null");
        this.pathVariables =
                Objects.requireNonNull(pathVariables, "pathVariables must not be null");
        this.queryParams = Objects.requireNonNull(queryParams, "queryParams must not be null");
        this.lowerCaseHeaders =
                Objects.requireNonNull(lowerCaseHeaders, "lowerCaseHeaders must not be null");
        this.cookies = Objects.requireNonNull(cookies, "cookies must not be null");
        this.body = Objects.requireNonNull(body, "body must not be null");
        this.remoteAddress =
                Objects.requireNonNull(remoteAddress, "remoteAddress must not be null");
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.scheme = scheme;
    }

    /**
     * The HTTP verb this request actually arrived as — the real incoming verb, always, even for the
     * automatic {@code HEAD}-from-{@code GET} route ({@link
     * org.kekrop.web.core.route.RouteMatch.Handled#bodyDropped()}): the handler invoked is the {@code
     * GET} one, but the request that triggered it was genuinely a {@code HEAD}, and reporting the truth
     * here costs the handler nothing (it never needs to branch on it to behave correctly) while staying
     * honest for a handler that does look.
     *
     * @return the actual HTTP verb, never {@code null}
     */
    public @NotNull HttpVerb verb() {
        return verb;
    }

    /**
     * The request's path, decoded and normalized the same way {@link org.kekrop.web.core.route.RouteTable}
     * matched it.
     *
     * @return the request path, never {@code null}
     */
    public @NotNull String path() {
        return path;
    }

    /**
     * The request target as received ({@code WEB-CORE-REQUEST-15}): the path of the request line with its
     * percent-encoding and trailing slash untouched, then {@code ?} and the raw query string when the request
     * has a query. Nothing is decoded; the idempotency fingerprint reads it.
     *
     * @return the request target, never {@code null}
     */
    public @NotNull String target() {
        return target;
    }

    /**
     * The path-variable bindings the route match already computed — see {@link
     * org.kekrop.web.core.route.RouteMatch.Handled#pathVariables()}. Empty for a route with no templates.
     *
     * @return an immutable, possibly empty map, never {@code null}
     */
    public @NotNull Map<String, String> pathVariables() {
        return pathVariables;
    }

    /**
     * The first value of the query parameter {@code name}, or {@code null} if it was not present at all.
     *
     * @param name the query parameter name, case-sensitive, never {@code null}
     * @return the first value, or {@code null} if absent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public @Nullable String queryParam(@NotNull String name) {
        List<String> values =
                queryParams.get(Objects.requireNonNull(name, "name must not be null"));
        return (values == null || values.isEmpty()) ? null : values.getFirst();
    }

    /**
     * Every value of the (possibly repeated) query parameter {@code name}, in the order they appeared in
     * the query string.
     *
     * @param name the query parameter name, case-sensitive, never {@code null}
     * @return an immutable, possibly empty list, never {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public @NotNull List<String> queryParams(@NotNull String name) {
        return queryParams.getOrDefault(
                Objects.requireNonNull(name, "name must not be null"), List.of());
    }

    /**
     * The whole value of the request header {@code name} as received, never cut at a comma; a header sent on
     * several lines gives the values of every line joined with {@code ", "} in arrival order (RFC 9110 section
     * 5.3). The value is neither trimmed nor unquoted ({@code WEB-CORE-REQUEST-12}). Use this for a header whose
     * value may itself contain a comma ({@code User-Agent}, a date); use {@link #headers(String)} for a list-shaped
     * one.
     *
     * @param name the header name, matched case-insensitively per HTTP §3.2, never {@code null}
     * @return the whole value ({@code ""} for a header sent empty), or {@code null} if the header was not sent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public @Nullable String header(@NotNull String name) {
        List<String> lines = lowerCaseHeaders.get(lowerCase(name));
        return (lines == null || lines.isEmpty()) ? null : String.join(", ", lines);
    }

    /**
     * Every comma-separated item of every line of the request header {@code name}, in arrival order, a comma
     * inside a quoted string not splitting an item; what happens to quotes, whitespace and empty items inside an
     * item is stated by {@code WEB-CORE-REQUEST-13} and {@code WEB-CORE-REQUEST-14}. The splitting does not know
     * the header's grammar, so a header that is not list-shaped yields fragments; read it with
     * {@link #header(String)} instead.
     *
     * @param name the header name, matched case-insensitively per HTTP §3.2, never {@code null}
     * @return an immutable list, empty if the header was not sent or carries no item, never {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public @NotNull List<String> headers(@NotNull String name) {
        List<String> lines = lowerCaseHeaders.getOrDefault(lowerCase(name), List.of());
        List<String> items = new ArrayList<>();
        for (String line : lines) {
            items.addAll(RequestExtraction.items(line));
        }
        return List.copyOf(items);
    }

    /**
     * This request's {@code Content-Type} header value, or {@code null} if it carries none — a named
     * convenience over {@link #header(String)}, since content-type inspection is the one header lookup
     * every {@code @Body} consumer needs.
     *
     * @return the whole {@code Content-Type} value as received, parameters such as {@code charset} included and
     *         not parsed, or {@code null} if the header was not sent
     */
    public @Nullable String contentType() {
        return header("content-type");
    }

    /**
     * The value of the inbound cookie {@code name} — a bare string, never the attributes a browser never
     * sends back (an inbound cookie is just a string).
     *
     * @param name the cookie name, case-sensitive per RFC 6265 §4.1.1, never {@code null}
     * @return the cookie's value, or {@code null} if no cookie by that name was sent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public @Nullable String cookie(@NotNull String name) {
        return cookies.get(Objects.requireNonNull(name, "name must not be null"));
    }

    /**
     * This request's body, as a stream — never buffered into a {@code byte[]} by this class itself.
     *
     * @return the request body stream, never {@code null}
     */
    public @NotNull InputStream body() {
        return body;
    }

    /**
     * The resolved client address — the socket peer address, always, UNLESS {@code web.trusted-proxies}
     * is configured and this request's own socket peer is one of the trusted entries, in which case this
     * is the address {@link org.kekrop.web.core.proxy.TrustedProxyResolver} resolved from the
     * {@code Forwarded}/{@code X-Forwarded-For} header instead (see {@code WEB-CLIENTIP-3}). With the
     * default empty list, {@code @ClientIp} is always the socket address. {@code RequestDispatchHandler}
     * and {@code SocketDispatchHandler} resolve this value exactly once, before this object is
     * constructed, so every reader — a generated
     * {@code @ClientIp} binding, {@link org.kekrop.web.core.cors.SocketOriginPolicy} — reads the identical
     * resolved value.
     *
     * @return the resolved client address, never {@code null}
     */
    public @NotNull String remoteAddress() {
        return remoteAddress;
    }

    /**
     * The resolved effective scheme (e.g. {@code "http"}/{@code "https"}) — {@code null} unless {@code
     * web.trusted-proxies} is configured, this request's own socket peer is trusted, AND the trusted peer
     * declared one via {@code X-Forwarded-Proto} or {@code Forwarded}'s own {@code proto=}.
     * Currently consumed only by {@link org.kekrop.web.core.cors.SocketOriginPolicy}'s own
     * WebSocket handshake {@code Origin} check ({@code WEB-CORE-CORS-15});
     * the {@code Secure}-cookie decision is deliberately NOT fed by this value.
     *
     * @return the resolved scheme, or {@code null} when it is not known
     */
    public @Nullable String scheme() {
        return scheme;
    }

    /**
     * The live {@link KekropWebConfig} the server that accepted this request is actually running with —
     * necessarily the one in force now, since this request cannot exist outside its own server's
     * lifetime. A generated dispatcher binding a multipart {@code @Body} reads this to
     * enforce the operator-configured upload limits {@code MultipartParser.parse} takes, rather than the
     * framework's own hardcoded defaults.
     *
     * @return this request's own server's config, never {@code null}
     */
    public @NotNull KekropWebConfig config() {
        return config;
    }

    private static @NotNull String lowerCase(@NotNull String name) {
        return Objects.requireNonNull(name, "name must not be null").toLowerCase(Locale.ROOT);
    }
}
