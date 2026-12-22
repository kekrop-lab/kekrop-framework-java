package org.kekrop.it.web.testroute;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The end-to-end oracle for a {@code @Route} controller declared under {@code src/test/java} ONLY:
 * starts a real {@link KekropWeb} server in-process on an OS-assigned ephemeral port,
 * once {@code process-test-classes} has already run the plugin's {@code generate-test} goal against this
 * project's own {@code target/test-classes} (the phase ordering the default Maven lifecycle already
 * guarantees), and asserts over real HTTP that:
 * <ol>
 *     <li>a request carrying a valid {@code Authorization} header succeeds, and the response body carries
 *         back exactly the identity {@link TestRouteAuthInterceptor#before} produced - proving the
 *         interceptor actually ran against the woven test route;</li>
 *     <li>a request carrying no {@code Authorization} header is refused with the exact status and
 *         machine-readable code {@link TestRouteRefusedException}'s own {@code @StatusCode}/{@code
 *         @ErrorCode} declare.</li>
 * </ol>
 * {@code KekropWeb.start(...)} discovers the woven dispatcher purely via {@code ServiceLoader} reading
 * {@code target/test-classes/META-INF/services/org.kekrop.web.core.server.KekropWebRouteRegistrar} - this
 * test never references the generated dispatcher class by name, exactly as {@code sample-app}'s own
 * {@code *IT} suites never do for a production route.
 */
class TestRouteEndpointTest {

    private static final @NotNull ObjectMapper MAPPER = new ObjectMapper();

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        KekropWebConfig config = KekropWebConfig.builder().port(0).build();
        web = KekropWeb.start(config);
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull URI uri(@NotNull String pathAndQuery) {
        return URI.create("http://localhost:" + web.port() + pathAndQuery);
    }

    // Pins WEB-E2E-TESTROUTE-1, WEB-E2E-TESTROUTE-2.
    @Test
    void aValidAuthorizationHeaderThreadsTheInterceptorsProducedIdentityIntoTheResponse() throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri("/test-route/whoami"))
                        .header("Authorization", "Bearer agent-007")
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.path("identity").asText()).isEqualTo("agent-007");
    }

    // Pins WEB-E2E-TESTROUTE-3.
    @Test
    void aMissingAuthorizationHeaderIsRefusedWithTheDeclaredStatusAndErrorCode() throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri("/test-route/whoami")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.path("code").asText()).isEqualTo("TEST_ROUTE_REFUSED");
    }
}
