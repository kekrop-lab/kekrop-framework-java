package org.kekrop.web.core.cors;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * Oracle for {@link SocketOriginPolicy} ({@code WEB-CORE-CORS-9}): no
 * {@code Origin} header at all is allowed, the same host/port the request itself arrived on is allowed
 * with no configuration, and any other origin falls through to {@link CorsPolicy}'s own configured
 * allowed-origin list exactly as an ordinary cross-origin HTTP call would.
 */
class SocketOriginPolicyTest {

    @Test
    void noOriginHeaderAtAllIsAllowed() {
        SocketOriginPolicy policy = policy(List.of());

        assertThat(policy.isAllowed(null, "localhost:8080", null)).isTrue();
    }

    @Test
    void theServersOwnHostIsAllowedWithNoConfigurationAtAll() {
        // The scheme-ignoring rule's accepted trade-off, pinned here rather than left implicit (see
        // the
        // class Javadoc's own "Accepted trade-off" paragraph): an http Origin is allowed exactly as
        // an
        // https one would be, whenever Host matches - a browser itself never conflates the two, so
        // this
        // is a genuine widening admitting one attacker class, not a rounding error.
        SocketOriginPolicy policy = policy(List.of());

        assertThat(policy.isAllowed("http://localhost:8080", "localhost:8080", null)).isTrue();
    }

    @Test
    void theServersOwnHostIsAllowedRegardlessOfTheOriginsOwnScheme() {
        // The direction this rule actually exists for: a TLS-terminating reverse proxy commonly
        // hands
        // this server a plain-HTTP request for a handshake the browser itself made over https - see
        // the
        // class Javadoc for why the scheme is never compared against the Host header's own
        // (nonexistent)
        // scheme, and for the accepted trade-off the OTHER direction (an http Origin) admits.
        SocketOriginPolicy policy = policy(List.of());

        assertThat(policy.isAllowed("https://localhost:8080", "localhost:8080", null)).isTrue();
    }

    @Test
    void aDifferentHostOrPortIsRefusedWhenNotOnTheConfiguredList() {
        SocketOriginPolicy policy = policy(List.of());

        assertThat(policy.isAllowed("http://evil.example.com", "localhost:8080", null)).isFalse();
        assertThat(policy.isAllowed("http://localhost:9090", "localhost:8080", null)).isFalse();
    }

    @Test
    void anOriginOnTheConfiguredAllowedListIsAllowedEvenThoughItIsNotTheServersOwnHost() {
        SocketOriginPolicy policy = policy(List.of("https://app.example.com"));

        assertThat(policy.isAllowed("https://app.example.com", "localhost:8080", null)).isTrue();
    }

    @Test
    void anOriginNotOnTheConfiguredListAndNotTheServersOwnHostIsRefused() {
        SocketOriginPolicy policy = policy(List.of("https://app.example.com"));

        assertThat(policy.isAllowed("https://evil.example.com", "localhost:8080", null)).isFalse();
    }

    @Test
    void aWildcardConfiguredOriginListAllowsAnyOrigin() {
        SocketOriginPolicy policy = policy(List.of("*"));

        assertThat(policy.isAllowed("https://anyone.example.com", "localhost:8080", null)).isTrue();
    }

    @Test
    void aMissingHostHeaderNeverMatchesAsSameHostButStillFallsThroughToTheConfiguredList() {
        SocketOriginPolicy policy = policy(List.of("https://app.example.com"));

        assertThat(policy.isAllowed("https://app.example.com", null, null)).isTrue();
        assertThat(policy.isAllowed("https://evil.example.com", null, null)).isFalse();
    }

    /**
     * Oracle for {@code effectiveScheme} — the WEB-CORE-CORS-15 supersession recorded in
     * {@code WEB-CORE-CORS-15}: once a trusted proxy declares the
     * effective scheme, the same-origin check additionally requires it to equal the Origin's own scheme.
     */
    @Test
    void aKnownEffectiveSchemeMatchingTheOriginsOwnSchemeIsAllowed() {
        SocketOriginPolicy policy = policy(List.of());

        assertThat(policy.isAllowed("https://localhost:8080", "localhost:8080", "https")).isTrue();
    }

    @Test
    void aKnownEffectiveSchemeThatDisagreesWithTheOriginsOwnSchemeIsRefused() {
        // The exact case WEB-CORE-CORS-13's own "seemingly stricter option" paragraph describes as
        // rejected when no
        // trusted-peer list exists, and adopted once one does: a plain-http Origin over a
        // connection
        // whose trusted proxy declared https is not treated as same-origin.
        SocketOriginPolicy policy = policy(List.of());

        assertThat(policy.isAllowed("http://localhost:8080", "localhost:8080", "https")).isFalse();
    }

    @Test
    void aKnownEffectiveSchemeStillFallsThroughToTheConfiguredAllowedList() {
        SocketOriginPolicy policy = policy(List.of("https://app.example.com"));

        assertThat(policy.isAllowed("https://app.example.com", "localhost:8080", "https")).isTrue();
    }

    @Test
    void anOriginWithoutPortMatchesAHostCarryingTheHttpsDefaultPort() {
        assertThat(policy(List.of()).isAllowed("https://example.com", "example.com:443", null))
                .isTrue();
    }

    @Test
    void anOriginCarryingTheHttpsDefaultPortMatchesAHostWithoutPort() {
        assertThat(policy(List.of()).isAllowed("https://example.com:443", "example.com", null))
                .isTrue();
    }

    @Test
    void anOriginWithoutPortMatchesAHostCarryingTheHttpDefaultPort() {
        assertThat(policy(List.of()).isAllowed("http://example.com", "example.com:80", null))
                .isTrue();
    }

    @Test
    void aNonDefaultOriginPortIsRefusedAgainstAHostWithTheDefaultPort() {
        assertThat(policy(List.of()).isAllowed("https://example.com:8443", "example.com:443", null))
                .isFalse();
    }

    @Test
    void anHttpsOriginWithoutPortIsRefusedAgainstAHostWithThePort80() {
        assertThat(policy(List.of()).isAllowed("https://example.com", "example.com:80", null))
                .isFalse();
    }

    @Test
    void anIpv6LiteralHostMatchesWithAndWithoutTheDefaultPort() {
        SocketOriginPolicy policy = policy(List.of());

        assertThat(policy.isAllowed("https://[::1]", "[::1]:443", null)).isTrue();
        assertThat(policy.isAllowed("https://[::1]:443", "[::1]", null)).isTrue();
        assertThat(policy.isAllowed("https://[::1]", "[::1]", null)).isTrue();
        assertThat(policy.isAllowed("https://[::1]:8443", "[::1]:443", null)).isFalse();
    }

    private static @NotNull SocketOriginPolicy policy(@NotNull List<String> allowedOrigins) {
        KekropWebConfig config =
                KekropWebConfig.builder().corsAllowedOrigins(allowedOrigins).build();
        return new SocketOriginPolicy(new CorsPolicy(config, Set.of()));
    }
}
