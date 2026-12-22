package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The interceptor oracle: {@link SecuredInterceptor}'s own produced value is threaded into
 * the {@link Secured @Secured}-annotated controller parameter, and — on refusal — the interceptor's own
 * thrown exception maps to its {@code @StatusCode} exactly like a controller method's own failure path.
 */
class InterceptorIT {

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

    private @NotNull URI uri(@NotNull String path) {
        return URI.create("http://localhost:" + web.port() + path);
    }

    // Pins WEB-E2E-SAMPLE-11.
    @Test
    void aValidAuthorizationHeaderProducesTheInterceptedIdentity() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/secure/whoami"))
                        .header("Authorization", "Bearer alice-token")
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        WhoAmI whoAmI = KekropJson.readValue(response.body(), WhoAmI.class);
        assertThat(whoAmI.user()).isEqualTo("alice-token");
    }

    // Pins WEB-E2E-SAMPLE-11.
    @Test
    void aMissingAuthorizationHeaderRefusesWithTheInterceptorsOwnStatusCode() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/secure/whoami")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        assertThat(response.body()).contains("\"status\":401");
    }

    // Pins WEB-E2E-SAMPLE-11.
    @Test
    void aMalformedAuthorizationHeaderAlsoRefuses() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/secure/whoami"))
                        .header("Authorization", "Basic not-a-bearer-token")
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(401);
    }
}
