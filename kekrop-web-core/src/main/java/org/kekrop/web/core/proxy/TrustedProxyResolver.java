package org.kekrop.web.core.proxy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.core.KekropWebCoreException;

/**
 * Resolves a request's real client address and scheme behind a trusted reverse proxy ({@code
 * WEB-CORE-PROXY-10}) — deliberately this framework's own small resolver,
 * never Jetty's {@code ForwardedRequestCustomizer}, which applies a forwarded header unconditionally,
 * with no trusted-peer list of its own (verified against Jetty's own sources).
 *
 * <p><b>Pure and unit-testable, exactly like {@link org.kekrop.web.core.cors.CorsPolicy} and
 * {@link org.kekrop.web.core.cors.SocketOriginPolicy}</b> — holds no Jetty type, and every input to
 * {@link #resolve} is a plain header-value string already extracted from the live request by its own
 * caller ({@code RequestDispatchHandler}/{@code SocketDispatchHandler}).
 *
 * <p><b>The algorithm, in order (the nginx {@code real_ip_recursive} / Tomcat {@code RemoteIpValve}
 * practice):</b>
 * <ol>
 *   <li>the socket peer that actually connected must itself be trusted (a configured
 *       {@code web.trusted-proxies} entry) — an untrusted peer's forwarding headers are ignored
 *       entirely, and the socket peer address is returned unchanged, with no scheme;</li>
 *   <li>when trusted, {@code Forwarded} (RFC 7239) is preferred over {@code X-Forwarded-For} whenever
 *       present at all — the two are never combined;</li>
 *   <li>the chosen header's {@code for=}/address values are walked <b>right to left</b>, skipping every
 *       trusted address, until an untrusted one is found — that is the resolved client address; if every
 *       value is trusted, the leftmost (first-added) value is used;</li>
 *   <li>a header that is PRESENT but does not parse into a clean list of address values — including a
 *       single value that is not itself a valid IPv4/IPv6 literal — falls back to the socket peer address
 *       WHOLESALE, never a partial guess built from whatever did parse;</li>
 *   <li>the effective scheme ({@code proto=} on {@code Forwarded}, or {@code X-Forwarded-Proto}) is read
 *       from the single hop closest to this server (the last comma-separated value) — the peer that is
 *       itself trusted and is the one actually declaring what it received — and is {@code null} whenever
 *       the socket peer is untrusted or the relevant header/parameter is absent;</li>
 *   <li>the scheme is honoured from a trusted peer even when NO address-forwarding value is present at
 *       all — a bare {@code X-Forwarded-Proto} with no {@code Forwarded}/{@code
 *       X-Forwarded-For} header, or a {@code Forwarded} header whose hop(s) carry {@code proto=} but no
 *       {@code for=} at all — resolves the scheme from it while the client address stays the socket
 *       peer; the scheme and the address are never coupled to one another's presence.</li>
 * </ol>
 */
public final class TrustedProxyResolver {

    private final @NotNull List<ProxyRange> trustedRanges;

    /**
     * Builds a resolver trusting the given addresses and CIDR ranges; an empty list trusts no peer.
     *
     * @param trustedProxies the {@code web.trusted-proxies} entries, validated by this very call — never
     *                        {@code null}
     * @throws NullPointerException   if {@code trustedProxies} is {@code null}
     * @throws KekropWebCoreException if any entry is not a valid IPv4/IPv6 address or CIDR range
     */
    public TrustedProxyResolver(@NotNull List<String> trustedProxies) {
        this.trustedRanges = parseRanges(trustedProxies);
    }

    /**
     * Validates {@code trustedProxies} the identical way the constructor above does, without building a
     * resolver — the hook {@link org.kekrop.web.core.config.KekropWebConfig}'s own compact constructor
     * uses to fail fast on a bad entry at construction time, without holding a resolver instance of its
     * own (a plain value carrier, WEB-CORE-CONFIG-6).
     *
     * @param trustedProxies the {@code web.trusted-proxies} entries to check, never {@code null}
     * @throws NullPointerException   if {@code trustedProxies} is {@code null}
     * @throws KekropWebCoreException if any entry is not a valid IPv4/IPv6 address or CIDR range
     */
    public static void validate(@NotNull List<String> trustedProxies) {
        parseRanges(trustedProxies);
    }

    private static @NotNull List<ProxyRange> parseRanges(@NotNull List<String> trustedProxies) {
        Objects.requireNonNull(trustedProxies, "trustedProxies");
        List<ProxyRange> ranges = new ArrayList<>();
        for (String entry : trustedProxies) {
            try {
                ranges.add(ProxyRange.parse(entry));
            } catch (IllegalArgumentException invalid) {
                throw new KekropWebCoreException(
                        "trusted-proxy entry '"
                                + entry
                                + "' is not a valid IP address or CIDR (IPv4/IPv6).",
                        invalid);
            }
        }
        return List.copyOf(ranges);
    }

    /**
     * Tells whether {@code address} is a literal IPv4/IPv6 address inside a configured trusted range.
     * A string that is not a literal is simply not trusted; it is never resolved through DNS.
     *
     * @param address a candidate address literal (no port, no brackets), never {@code null}
     * @return {@code true} when {@code address} parses as an IPv4/IPv6 literal AND falls inside one of
     *         the configured trusted ranges
     * @throws NullPointerException if {@code address} is {@code null}
     */
    public boolean isTrusted(@NotNull String address) {
        Objects.requireNonNull(address, "address");
        byte[] parsed = LiteralAddress.parse(address);
        if (parsed == null) {
            return false;
        }
        for (ProxyRange range : trustedRanges) {
            if (range.contains(parsed)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves the client address and effective scheme of one request by the algorithm in the class
     * Javadoc. Never throws for a malformed header: it falls back to the socket peer address.
     *
     * @param socketPeerAddress    the address the connection actually arrived from, never {@code null}
     * @param forwardedHeader      the inbound {@code Forwarded} header value, or {@code null} if absent
     * @param xForwardedForHeader  the inbound {@code X-Forwarded-For} header value, or {@code null} if
     *                             absent
     * @param xForwardedProtoHeader the inbound {@code X-Forwarded-Proto} header value, or {@code null}
     *                              if absent — read only when {@code forwardedHeader} is itself absent
     *                              ({@code Forwarded}'s own {@code proto=} wins when both are present)
     * @return the resolved client address and effective scheme, never {@code null} itself
     * @throws NullPointerException if {@code socketPeerAddress} is {@code null}
     */
    public @NotNull Resolution resolve(
            @NotNull String socketPeerAddress,
            @Nullable String forwardedHeader,
            @Nullable String xForwardedForHeader,
            @Nullable String xForwardedProtoHeader) {
        Objects.requireNonNull(socketPeerAddress, "socketPeerAddress");
        if (!isTrusted(socketPeerAddress)) {
            return new Resolution(socketPeerAddress, null);
        }
        if (forwardedHeader != null) {
            return resolveFromForwarded(socketPeerAddress, forwardedHeader);
        }
        if (xForwardedForHeader != null) {
            return resolveFromXForwardedFor(
                    socketPeerAddress, xForwardedForHeader, xForwardedProtoHeader);
        }
        // No address-forwarding header at all - a bare X-Forwarded-Proto is still honoured from a
        // trusted peer: the scheme and the client address are never coupled to each other.
        String scheme =
                xForwardedProtoHeader != null ? lastCommaValue(xForwardedProtoHeader) : null;
        return new Resolution(socketPeerAddress, scheme);
    }

    private @NotNull Resolution resolveFromXForwardedFor(
            @NotNull String socketPeerAddress,
            @NotNull String xForwardedForHeader,
            @Nullable String xForwardedProtoHeader) {
        List<String> rawValues = splitComma(xForwardedForHeader);
        if (rawValues.isEmpty()) {
            return new Resolution(socketPeerAddress, null);
        }
        List<String> normalized = new ArrayList<>(rawValues.size());
        for (String raw : rawValues) {
            if (LiteralAddress.parse(raw) == null) {
                return new Resolution(socketPeerAddress, null);
            }
            normalized.add(raw);
        }
        String client = resolveClientFromChain(normalized);
        String scheme =
                xForwardedProtoHeader != null ? lastCommaValue(xForwardedProtoHeader) : null;
        return new Resolution(client, scheme);
    }

    private @NotNull Resolution resolveFromForwarded(
            @NotNull String socketPeerAddress, @NotNull String forwardedHeader) {
        List<Map<String, String>> hops = parseForwardedHops(forwardedHeader);
        if (hops == null || hops.isEmpty()) {
            return new Resolution(socketPeerAddress, null);
        }
        String scheme = hops.getLast().get("proto");
        boolean anyForPresent = hops.stream().anyMatch(hop -> hop.get("for") != null);
        if (!anyForPresent) {
            // No hop carries a "for=" at all - a legitimately address-less Forwarded header (e.g.
            // "Forwarded: proto=https"), never the malformed case below. The scheme is still
            // honoured; the client address stays the socket peer.
            return new Resolution(socketPeerAddress, scheme);
        }
        List<String> normalized = new ArrayList<>(hops.size());
        for (Map<String, String> hop : hops) {
            String forValue = hop.get("for");
            String candidate = forValue == null ? null : stripForwardedNodeIdentifier(forValue);
            if (candidate == null || LiteralAddress.parse(candidate) == null) {
                return new Resolution(socketPeerAddress, null);
            }
            normalized.add(candidate);
        }
        String client = resolveClientFromChain(normalized);
        return new Resolution(client, scheme);
    }

    /** Walks {@code chain} right to left, skipping every trusted address; the leftmost if all are trusted. */
    private @NotNull String resolveClientFromChain(@NotNull List<String> chain) {
        for (int i = chain.size() - 1; i >= 0; i--) {
            String candidate = chain.get(i);
            if (!isTrusted(candidate)) {
                return candidate;
            }
        }
        return chain.getFirst();
    }

    private static @NotNull List<String> splitComma(@NotNull String header) {
        List<String> values = new ArrayList<>();
        for (String part : header.split(",", -1)) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                values.add(trimmed);
            }
        }
        return values;
    }

    private static @Nullable String lastCommaValue(@NotNull String header) {
        String[] parts = header.split(",", -1);
        String last = parts[parts.length - 1].trim();
        return last.isEmpty() ? null : last;
    }

    /**
     * Parses an RFC 7239 {@code Forwarded} header value into its ordered hops, each a lower-cased
     * key-to-value map ({@code for}/{@code proto}/{@code by}/{@code host}, quoted values unquoted) — or
     * {@code null} when the value does not honour that framing at all (an empty hop, or a
     * {@code key=value} pair missing its {@code =}), the "never a partial guess" fallback case.
     */
    private static @Nullable List<Map<String, String>> parseForwardedHops(@NotNull String header) {
        List<Map<String, String>> hops = new ArrayList<>();
        for (String segment : header.split(",", -1)) {
            String trimmedSegment = segment.trim();
            if (trimmedSegment.isEmpty()) {
                return null;
            }
            Map<String, String> hop = new LinkedHashMap<>();
            for (String pair : trimmedSegment.split(";")) {
                String trimmedPair = pair.trim();
                int equals = trimmedPair.indexOf('=');
                if (equals <= 0) {
                    return null;
                }
                String key = trimmedPair.substring(0, equals).trim().toLowerCase(Locale.ROOT);
                String value = trimmedPair.substring(equals + 1).trim();
                if (value.length() >= 2
                        && value.charAt(0) == '"'
                        && value.charAt(value.length() - 1) == '"') {
                    value = value.substring(1, value.length() - 1);
                }
                hop.put(key, value);
            }
            hops.add(hop);
        }
        return hops;
    }

    /**
     * Strips an RFC 7239 {@code for=} node identifier down to a bare address literal: brackets (and any
     * trailing {@code :port}) around an IPv6 literal, or a trailing {@code :port} on a bare IPv4 literal.
     * An obfuscated identifier (RFC 7239's {@code "unknown"} or a {@code _}-prefixed token) is left as-is
     * and rejected downstream by {@link LiteralAddress#parse} — this framework never trusts one.
     */
    private static @Nullable String stripForwardedNodeIdentifier(@NotNull String value) {
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.charAt(0) == '[') {
            int close = trimmed.indexOf(']');
            return close < 0 ? null : trimmed.substring(1, close);
        }
        long colons = trimmed.chars().filter(c -> c == ':').count();
        if (colons == 1) {
            // A bare IPv4 literal with a ":port" suffix - the one shape RFC 7239 allows without
            // brackets.
            return trimmed.substring(0, trimmed.indexOf(':'));
        }
        return trimmed;
    }

    /**
     * The outcome of {@link #resolve} — the resolved client address, and the effective scheme if known.
     *
     * @param address the resolved client address, never {@code null}
     * @param scheme  the effective scheme, or {@code null} when it is not known (the peer is untrusted,
     *                or no forwarded-scheme value was supplied, or the address-forwarding header is
     *                malformed: an unparseable, empty or non-address {@code Forwarded} or
     *                {@code X-Forwarded-For} value discards the whole header, so the address is the
     *                socket peer and the scheme is {@code null} even when a scheme header was present)
     */
    public record Resolution(@NotNull String address, @Nullable String scheme) {}
}
