package org.kekrop.web.core.cors;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Decides whether a WebSocket handshake's inbound {@code Origin} may proceed ({@code WEB-CORE-CORS-9}) —
 * the handshake-time counterpart of {@link CorsPolicy}, and
 * deliberately NOT the identical rule.
 *
 * <p>A browser applies no same-origin or CORS check to a handshake, so the server is the only place the
 * check can happen ({@code WEB-CORE-CORS-12}), and {@link CorsPolicy}'s configured origin list used
 * verbatim would refuse every same-origin socket on a deployment that never configured CORS
 * ({@code WEB-CORE-CORS-11}). The rule applied instead, in order:
 * <ol>
 *   <li>no {@code Origin} header at all — a non-browser client (a native app, a CLI, a server-to-server
 *       caller) — is allowed: it is not a browser-mediated request in the first place, so refusing it
 *       buys no security and only breaks ordinary tooling;</li>
 *   <li>{@code Origin} naming the same host and port the request itself arrived on (its own inbound
 *       {@code Host} header) — the same-origin case — is allowed, with <b>no configuration required</b>;</li>
 *   <li>anything else must appear in {@link CorsPolicy}'s own configured allowed-origin list (or that
 *       list's wildcard token), exactly as an ordinary cross-origin HTTP call must. A deployment that
 *       genuinely wants a cross-origin front end to open sockets configures
 *       {@link org.kekrop.web.core.config.KekropWebConfig#corsAllowedOrigins()} exactly as it already
 *       would for ordinary CORS — no separate setting exists, or is needed, for the socket half.</li>
 * </ol>
 *
 * <p><b>An absent port is the default port of the {@code Origin}'s scheme.</b> A browser omits the default
 * port from {@code Origin}, while a {@code Host} behind a proxy may carry it, so both sides resolve an absent
 * port ({@code https} to 443, {@code http} to 80) before comparing; a scheme with no known default keeps the
 * port as written, and a different port is still not the same origin.
 *
 * <p><b>The scheme is never compared unless {@code effectiveScheme} is non-{@code null}.</b> The inbound
 * {@code Host} header carries no scheme and a TLS-terminating proxy hides the one the browser used, so
 * comparing schemes would refuse a genuine same-origin socket; {@code WEB-CORE-CORS-13} records the
 * accepted trade-off and its operator mitigation. When {@code effectiveScheme} is non-{@code null} (the
 * scheme a trusted proxy declared, {@code WEB-CORE-CORS-15}), the same-origin check additionally
 * requires {@code origin}'s scheme to equal it.
 */
public final class SocketOriginPolicy {

    private final @NotNull CorsPolicy cors;

    /**
     * Creates the handshake policy over {@code cors}.
     *
     * @param cors the module's own configured CORS policy, reused here for its allowed-origin list —
     *             never a second, independent configuration surface; never {@code null}
     * @throws NullPointerException if {@code cors} is {@code null}
     */
    public SocketOriginPolicy(@NotNull CorsPolicy cors) {
        this.cors = Objects.requireNonNull(cors, "cors must not be null");
    }

    /**
     * Decides whether a handshake carrying {@code origin} may proceed — see the class Javadoc for the
     * exact rule.
     *
     * @param origin          the inbound {@code Origin} header value, or {@code null} when the request
     *                        carried none
     * @param requestHost     the inbound {@code Host} header value, or {@code null} when the request
     *                        carried none
     * @param effectiveScheme the resolved effective scheme ({@link
     * org.kekrop.web.core.server.KekropWebRequest#scheme()}), or
     *                        {@code null} when it is not known — see the class Javadoc's paragraph on the
     *                        scheme for exactly what a non-{@code null} value changes
     * @return {@code true} when the handshake may proceed
     */
    public boolean isAllowed(
            @Nullable String origin,
            @Nullable String requestHost,
            @Nullable String effectiveScheme) {
        if (origin == null) {
            return true;
        }
        if (isSameOrigin(origin, requestHost, effectiveScheme)) {
            return true;
        }
        return !cors.corsHeaders(origin).isEmpty();
    }

    private static boolean isSameOrigin(
            @NotNull String origin,
            @Nullable String requestHost,
            @Nullable String effectiveScheme) {
        if (requestHost == null) {
            return false;
        }
        // An absent port means the scheme's default (RFC 6454): browsers omit it from Origin while
        // a proxy may
        // write it into Host. Both sides resolve against the Origin's scheme, the only one known
        // for sure.
        int defaultPort = defaultPortOf(schemeOf(origin));
        String originAuthority = authorityOf(origin, defaultPort);
        String requestAuthority = authorityOf("http://" + requestHost, defaultPort);
        if (originAuthority == null || !originAuthority.equals(requestAuthority)) {
            return false;
        }
        if (effectiveScheme == null) {
            return true;
        }
        String originScheme = schemeOf(origin);
        return originScheme != null && originScheme.equalsIgnoreCase(effectiveScheme);
    }

    /** The default port of a lower-cased scheme, or {@code -1} when the scheme is unknown or has none. */
    private static int defaultPortOf(@Nullable String scheme) {
        if ("https".equals(scheme)) {
            return 443;
        }
        if ("http".equals(scheme)) {
            return 80;
        }
        return -1;
    }

    /** The lower-cased scheme of a URI-shaped value, or {@code null} when it cannot be parsed as one. */
    private static @Nullable String schemeOf(@NotNull String uriLike) {
        try {
            String scheme = new URI(uriLike).getScheme();
            return scheme == null ? null : scheme.toLowerCase(Locale.ROOT);
        } catch (URISyntaxException malformed) {
            return null;
        }
    }

    /**
     * The lower-cased {@code host[:port]} authority of a URI-shaped value, or {@code null} when it
     * cannot be parsed as one, or carries no host at all. The scheme is read only to satisfy {@link URI}'s
     * own parser (an authority-only string with no scheme is not a valid absolute URI) — see the class
     * Javadoc for why it is never itself compared. An absent port is replaced by {@code defaultPort}
     * when that is not {@code -1}, so {@code example.com} and {@code example.com:443} compare equal
     * under {@code https}.
     */
    private static @Nullable String authorityOf(@NotNull String uriLike, int defaultPort) {
        try {
            URI uri = new URI(uriLike);
            String host = uri.getHost();
            if (host == null) {
                return null;
            }
            String lowerCaseHost = host.toLowerCase(Locale.ROOT);
            int port = uri.getPort() == -1 ? defaultPort : uri.getPort();
            return port == -1 ? lowerCaseHost : lowerCaseHost + ":" + port;
        } catch (URISyntaxException malformed) {
            return null;
        }
    }
}
