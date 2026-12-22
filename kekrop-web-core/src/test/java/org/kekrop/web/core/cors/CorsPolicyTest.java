package org.kekrop.web.core.cors;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.route.HttpVerb;

/**
 * Oracle for {@link CorsPolicy}: everything forbidden by default, exact-string origin
 * matching (never an unconditional echo), the derived verbs/headers reaching the response headers
 * unchanged, and {@code Vary: Origin} exactly when the allowed value is not the static wildcard.
 *
 * <p>Pins {@code WEB-CORE-CORS-1}, {@code WEB-CORE-CORS-2}.
 */
class CorsPolicyTest {

    @Test
    void anEmptyAllowedOriginListForbidsEveryOrigin() {
        CorsPolicy cors = new CorsPolicy(config(List.of(), false, 0), Set.of());

        assertThat(cors.corsHeaders("https://app.example.com")).isEmpty();
    }

    @Test
    void anOriginNotOnTheConfiguredListIsRefused() {
        CorsPolicy cors =
                new CorsPolicy(config(List.of("https://app.example.com"), false, 0), Set.of());

        assertThat(cors.corsHeaders("https://other.example.com")).isEmpty();
    }

    @Test
    void anOriginOnTheConfiguredListIsEchoedBackExactly() {
        CorsPolicy cors =
                new CorsPolicy(config(List.of("https://app.example.com"), false, 0), Set.of());

        assertThat(cors.corsHeaders("https://app.example.com"))
                .containsEntry("Access-Control-Allow-Origin", "https://app.example.com")
                .containsEntry("Vary", "Origin")
                .doesNotContainKey("Access-Control-Allow-Credentials");
    }

    @Test
    void aDifferentOriginIsNeverEchoedBackAsAConvenienceInsteadOfTheWildcard() {
        // The wildcard-configured case never echoes the REQUEST's own origin - it always returns
        // the
        // literal "*" token, regardless of which origin actually asked:
        // echoing the request's Origin back instead of "*" is deliberately not implemented.
        CorsPolicy cors = new CorsPolicy(config(List.of("*"), false, 0), Set.of());

        assertThat(cors.corsHeaders("https://anyone.example.com"))
                .containsEntry("Access-Control-Allow-Origin", "*")
                .doesNotContainKey("Vary");
    }

    @Test
    void credentialsHeaderIsAttachedOnlyWhenConfiguredAndOriginIsAllowed() {
        CorsPolicy allowingCredentials =
                new CorsPolicy(config(List.of("https://app.example.com"), true, 0), Set.of());
        CorsPolicy notAllowingCredentials =
                new CorsPolicy(config(List.of("https://app.example.com"), false, 0), Set.of());

        assertThat(allowingCredentials.corsHeaders("https://app.example.com"))
                .containsEntry("Access-Control-Allow-Credentials", "true");
        assertThat(notAllowingCredentials.corsHeaders("https://app.example.com"))
                .doesNotContainKey("Access-Control-Allow-Credentials");
    }

    @Test
    void preflightHeadersAddMethodsHeadersAndMaxAgeOnTopOfTheOrdinaryCorsHeaders() {
        CorsPolicy cors =
                new CorsPolicy(
                        config(List.of("https://app.example.com"), true, 600),
                        Set.of("X-Request-Id", "Authorization"));

        Map<String, String> headers =
                cors.preflightHeaders(
                        "https://app.example.com", Set.of(HttpVerb.GET, HttpVerb.POST));

        assertThat(headers)
                .containsEntry("Access-Control-Allow-Origin", "https://app.example.com")
                .containsEntry("Access-Control-Allow-Credentials", "true")
                .containsEntry("Access-Control-Allow-Methods", "GET, POST")
                .containsEntry("Access-Control-Allow-Headers", "Authorization, X-Request-Id")
                .containsEntry("Access-Control-Max-Age", "600");
    }

    @Test
    void preflightHeadersOmitAllowMethodsWhenNoRouteIsRegisteredAtThePath() {
        CorsPolicy cors =
                new CorsPolicy(config(List.of("https://app.example.com"), false, 3600), Set.of());

        Map<String, String> headers = cors.preflightHeaders("https://app.example.com", Set.of());

        assertThat(headers)
                .doesNotContainKey("Access-Control-Allow-Methods")
                .containsEntry("Access-Control-Allow-Origin", "https://app.example.com");
    }

    @Test
    void preflightHeadersOmitAllowHeadersWhenNothingWasDeclared() {
        CorsPolicy cors =
                new CorsPolicy(config(List.of("https://app.example.com"), false, 3600), Set.of());

        Map<String, String> headers =
                cors.preflightHeaders("https://app.example.com", Set.of(HttpVerb.GET));

        assertThat(headers).doesNotContainKey("Access-Control-Allow-Headers");
    }

    @Test
    void preflightHeadersAreEmptyWhenTheOriginIsNotAllowedAtAll() {
        CorsPolicy cors =
                new CorsPolicy(config(List.of("https://app.example.com"), false, 3600), Set.of());

        assertThat(cors.preflightHeaders("https://other.example.com", Set.of(HttpVerb.GET)))
                .isEmpty();
    }

    private static @NotNull KekropWebConfig config(
            @NotNull List<String> allowedOrigins, boolean allowCredentials, int maxAgeSeconds) {
        return KekropWebConfig.builder()
                .corsAllowedOrigins(allowedOrigins)
                .corsAllowCredentials(allowCredentials)
                .corsMaxAgeSeconds(maxAgeSeconds)
                .build();
    }

    @Test
    void originMatchingIsCaseSensitive() {
        CorsPolicy cors =
                new CorsPolicy(config(List.of("https://app.example.com"), false, 0), Set.of());

        assertThat(cors.corsHeaders("HTTPS://APP.EXAMPLE.COM")).isEmpty();
    }

    @Test
    @SuppressWarnings("DataFlowIssue")
    void aNullOriginIsANullPointerException() {
        CorsPolicy cors =
                new CorsPolicy(config(List.of("https://app.example.com"), false, 0), Set.of());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> cors.corsHeaders(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void credentialsAreNeverAttachedForADisallowedOrigin() {
        CorsPolicy cors =
                new CorsPolicy(config(List.of("https://app.example.com"), true, 0), Set.of());

        assertThat(cors.corsHeaders("https://other.example.com")).isEmpty();
    }

    @Test
    void theMaxAgeIsAlwaysPresentOnAnAllowedPreflightEvenWhenZero() {
        CorsPolicy cors =
                new CorsPolicy(config(List.of("https://app.example.com"), false, 0), Set.of());

        assertThat(cors.preflightHeaders("https://app.example.com", Set.of(HttpVerb.GET)))
                .containsEntry("Access-Control-Max-Age", "0");
    }
}
