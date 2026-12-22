package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * The end-to-end oracle for the CORS mechanism: a real {@link KekropWeb} instance,
 * configured with a real allowed-origin list, serving the routes {@link EndToEndRouteRegistrar}
 * registers ({@code ServiceLoader}-discovered exactly like {@link KekropWebEndToEndTest}) — proving the
 * preflight response, the ordinary-response headers, the disallowed-origin refusal and the
 * declared-header-names aggregation actually reach the wire, not only
 * {@code org.kekrop.web.core.cors.CorsPolicyTest}'s pure-logic assertions.
 *
 * <p>Pins {@code WEB-CORE-CORS-3}, {@code WEB-CORE-CORS-4}, {@code WEB-CORE-CORS-17}.
 */
class KekropWebCorsEndToEndTest {

    private static final @NotNull String ALLOWED_ORIGIN = "https://app.example.com";
    private static final @NotNull String DISALLOWED_ORIGIN = "https://evil.example.com";

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    private void startServer(boolean allowCredentials) {
        startServer(allowCredentials, List.of());
    }

    private void startServer(boolean allowCredentials, @NotNull List<String> exposedHeaders) {
        KekropWebConfig config =
                KekropWebConfig.builder()
                        .port(0)
                        .corsAllowedOrigins(List.of(ALLOWED_ORIGIN))
                        .corsAllowCredentials(allowCredentials)
                        .corsMaxAgeSeconds(60)
                        .corsExposedHeaders(exposedHeaders)
                        .build();
        web = KekropWeb.start(config);
    }

    private @NotNull HttpResponse<String> get(@NotNull String path, @Nullable String origin)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(path));
        if (origin != null) {
            request.header("Origin", origin);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private @NotNull URI uri(@NotNull String pathAndQuery) {
        return URI.create("http://localhost:" + web.port() + pathAndQuery);
    }

    @Test
    void aPreflightForAnAllowedOriginIsAnsweredWithTheDerivedVerbsAndDeclaredHeaders()
            throws Exception {
        startServer(true);

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                                .header("Origin", ALLOWED_ORIGIN)
                                .header("Access-Control-Request-Method", "GET")
                                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin"))
                .hasValue(ALLOWED_ORIGIN);
        assertThat(response.headers().firstValue("Access-Control-Allow-Credentials"))
                .hasValue("true");
        assertThat(response.headers().firstValue("Access-Control-Allow-Methods"))
                .hasValueSatisfying(value -> assertThat(value).contains("GET").contains("HEAD"));
        assertThat(response.headers().firstValue("Access-Control-Allow-Headers"))
                .hasValue(EndToEndRouteRegistrar.DECLARED_HEADER_NAME);
        assertThat(response.headers().firstValue("Access-Control-Max-Age")).hasValue("60");
    }

    @Test
    void aPreflightForADisallowedOriginCarriesNoCorsHeaderAtAll() throws Exception {
        startServer(false);

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                                .header("Origin", DISALLOWED_ORIGIN)
                                .header("Access-Control-Request-Method", "GET")
                                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        assertThat(response.headers().firstValue("Access-Control-Allow-Methods")).isEmpty();
    }

    @Test
    void anOrdinaryRequestFromAnAllowedOriginCarriesTheAllowOriginHeader() throws Exception {
        startServer(false);

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                                .header("Origin", ALLOWED_ORIGIN)
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin"))
                .hasValue(ALLOWED_ORIGIN);
        assertThat(response.body()).isEqualTo("{\"message\":\"hello, world\"}");
    }

    @Test
    void anOrdinaryRequestFromADisallowedOriginCarriesNoCorsHeaderButStillGetsAnOrdinaryResponse()
            throws Exception {
        startServer(false);

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                                .header("Origin", DISALLOWED_ORIGIN)
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        // The server still answers the request normally - CORS is enforced by the BROWSER,
        // client-side,
        // never by this server refusing the request itself (this class's own Javadoc, and
        // CorsPolicy's).
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    }

    @Test
    void aPlainRequestCarryingNoOriginAtAllGetsNoCorsHeaderAndIsUnaffected() throws Exception {
        startServer(false);

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH)).build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    }

    @Test
    void anOrdinaryOptionsRequestWithNoAccessControlRequestMethodStillGetsTheTablesOwnAnswer()
            throws Exception {
        startServer(false);

        // OPTIONS + Origin but no Access-Control-Request-Method is NOT a CORS preflight - it must
        // still
        // fall through to RouteTable's own OPTIONS handling (Allow header), never CorsPolicy's.
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.GREETING_PATH))
                                .header("Origin", ALLOWED_ORIGIN)
                                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.headers().firstValue("Allow"))
                .hasValueSatisfying(value -> assertThat(value).contains("GET").contains("HEAD"));
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin"))
                .hasValue(ALLOWED_ORIGIN);
    }

    @Test
    void aGenuinePreflightIsAnswered204WithNoBodyAndNeverReachesAConsumersOwnOptionsHandler()
            throws Exception {
        startServer(false);
        int before = EndToEndRouteRegistrar.OPTIONS_HANDLER_CALLS.get();

        HttpResponse<String> preflight =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.OPTIONS_OVERRIDE_PATH))
                                .header("Origin", ALLOWED_ORIGIN)
                                .header("Access-Control-Request-Method", "GET")
                                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(preflight.statusCode()).isEqualTo(204);
        assertThat(preflight.body()).isEmpty();
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin"))
                .hasValue(ALLOWED_ORIGIN);
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Methods"))
                .hasValue("GET, HEAD, OPTIONS");
        assertThat(EndToEndRouteRegistrar.OPTIONS_HANDLER_CALLS.get()).isEqualTo(before);

        HttpResponse<String> ordinary =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.OPTIONS_OVERRIDE_PATH))
                                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(ordinary.statusCode()).isEqualTo(200);
        assertThat(ordinary.body()).contains("consumer-options");
        assertThat(EndToEndRouteRegistrar.OPTIONS_HANDLER_CALLS.get()).isEqualTo(before + 1);
    }

    @Test
    void theAllowedOriginsHeadersAppearOnErrorResponsesAndADisallowedOriginIsNeverRefused()
            throws Exception {
        startServer(false);

        HttpResponse<String> notFound =
                client.send(
                        HttpRequest.newBuilder(uri("/no-such-route"))
                                .header("Origin", ALLOWED_ORIGIN)
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> serverError =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.FAILING_PATH))
                                .header("Origin", ALLOWED_ORIGIN)
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> disallowedNotFound =
                client.send(
                        HttpRequest.newBuilder(uri("/no-such-route"))
                                .header("Origin", DISALLOWED_ORIGIN)
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(notFound.statusCode()).isEqualTo(404);
        assertThat(notFound.headers().firstValue("Access-Control-Allow-Origin"))
                .hasValue(ALLOWED_ORIGIN);
        assertThat(serverError.statusCode()).isEqualTo(500);
        assertThat(serverError.headers().firstValue("Access-Control-Allow-Origin"))
                .hasValue(ALLOWED_ORIGIN);
        assertThat(disallowedNotFound.statusCode()).isEqualTo(404);
        assertThat(disallowedNotFound.headers().firstValue("Access-Control-Allow-Origin"))
                .isEmpty();
        assertThat(disallowedNotFound.body()).isEqualTo(notFound.body());
    }

    // WEB-CORE-CORS-17: the configured names reach an allowed origin's ordinary response, in order.
    @Test
    void aGetFromAnAllowedOriginCarriesTheConfiguredExposedHeadersInConfigurationOrder()
            throws Exception {
        startServer(false, List.of("ETag", "Retry-After"));

        HttpResponse<String> response = get(EndToEndRouteRegistrar.ETAG_PATH, ALLOWED_ORIGIN);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("ETag")).hasValue("\"v1\"");
        assertThat(response.headers().allValues("Access-Control-Expose-Headers"))
                .containsExactly("ETag, Retry-After");
    }

    @Test
    void a429ErrorResponseToAnAllowedOriginCarriesTheExposedHeadersAndItsRetryAfter()
            throws Exception {
        startServer(false, List.of("ETag", "Retry-After"));

        HttpResponse<String> response =
                get(EndToEndRouteRegistrar.RATE_LIMITED_PATH, ALLOWED_ORIGIN);

        assertThat(response.statusCode()).isEqualTo(429);
        assertThat(response.headers().firstValue("Retry-After"))
                .hasValue(String.valueOf(EndToEndRouteRegistrar.RATE_LIMITED_RETRY_AFTER_SECONDS));
        assertThat(response.headers().allValues("Access-Control-Expose-Headers"))
                .containsExactly("ETag, Retry-After");
    }

    @Test
    void a404And500ResponsesToAnAllowedOriginCarryTheExposedHeaders() throws Exception {
        startServer(false, List.of("ETag", "Retry-After"));

        HttpResponse<String> notFound = get("/no-such-route", ALLOWED_ORIGIN);
        HttpResponse<String> serverError = get(EndToEndRouteRegistrar.FAILING_PATH, ALLOWED_ORIGIN);

        assertThat(notFound.statusCode()).isEqualTo(404);
        assertThat(notFound.headers().allValues("Access-Control-Expose-Headers"))
                .containsExactly("ETag, Retry-After");
        assertThat(serverError.statusCode()).isEqualTo(500);
        assertThat(serverError.headers().allValues("Access-Control-Expose-Headers"))
                .containsExactly("ETag, Retry-After");
    }

    @Test
    void aDisallowedOriginGetsNoExposedHeadersOnAnOrdinaryOrAnErrorResponse() throws Exception {
        startServer(false, List.of("ETag", "Retry-After"));

        HttpResponse<String> ordinary = get(EndToEndRouteRegistrar.ETAG_PATH, DISALLOWED_ORIGIN);
        HttpResponse<String> error =
                get(EndToEndRouteRegistrar.RATE_LIMITED_PATH, DISALLOWED_ORIGIN);

        assertThat(ordinary.statusCode()).isEqualTo(200);
        assertThat(ordinary.headers().firstValue("Access-Control-Expose-Headers")).isEmpty();
        assertThat(error.statusCode()).isEqualTo(429);
        assertThat(error.headers().firstValue("Access-Control-Expose-Headers")).isEmpty();
    }

    @Test
    void aRequestWithoutOriginGetsNoExposedHeaders() throws Exception {
        startServer(false, List.of("ETag", "Retry-After"));

        HttpResponse<String> response = get(EndToEndRouteRegistrar.ETAG_PATH, null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Access-Control-Expose-Headers")).isEmpty();
    }

    @Test
    void aPreflightCarriesNoExposedHeadersEvenWhenTheyAreConfigured() throws Exception {
        startServer(false, List.of("ETag", "Retry-After"));

        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(uri(EndToEndRouteRegistrar.ETAG_PATH))
                                .header("Origin", ALLOWED_ORIGIN)
                                .header("Access-Control-Request-Method", "GET")
                                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin"))
                .hasValue(ALLOWED_ORIGIN);
        assertThat(response.headers().firstValue("Access-Control-Expose-Headers")).isEmpty();
    }

    @Test
    void theEmptyDefaultSendsNoExposedHeadersToAnAllowedOrigin() throws Exception {
        startServer(false);

        HttpResponse<String> ordinary = get(EndToEndRouteRegistrar.ETAG_PATH, ALLOWED_ORIGIN);
        HttpResponse<String> error = get(EndToEndRouteRegistrar.RATE_LIMITED_PATH, ALLOWED_ORIGIN);

        assertThat(ordinary.headers().firstValue("Access-Control-Allow-Origin"))
                .hasValue(ALLOWED_ORIGIN);
        assertThat(ordinary.headers().firstValue("Access-Control-Expose-Headers")).isEmpty();
        assertThat(error.headers().firstValue("Access-Control-Expose-Headers")).isEmpty();
    }
}
