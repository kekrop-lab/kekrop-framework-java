package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The CORS oracle: a preflight for an allowed origin is answered with the derived verbs;
 * a preflight for a disallowed origin carries no CORS header at all — the request is still answered,
 * since CORS is enforced by the browser, never by this server refusing the request itself.
 */
class CorsIT {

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

    private void startServer() {
        KekropWebConfig config = KekropWebConfig.builder()
                .port(0)
                .corsAllowedOrigins(List.of(ALLOWED_ORIGIN))
                .corsAllowCredentials(false)
                .corsMaxAgeSeconds(60)
                .build();
        web = KekropWeb.start(config);
    }

    private @NotNull URI uri(@NotNull String path) {
        return URI.create("http://localhost:" + web.port() + path);
    }

    // Pins WEB-E2E-SAMPLE-14.
    @Test
    void aPreflightForAnAllowedOriginIsAnsweredWithTheDerivedVerbs() throws Exception {
        startServer();

        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/items/7"))
                        .header("Origin", ALLOWED_ORIGIN)
                        .header("Access-Control-Request-Method", "GET")
                        .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).hasValue(ALLOWED_ORIGIN);
        assertThat(response.headers().firstValue("Access-Control-Allow-Methods"))
                .hasValueSatisfying(value -> assertThat(value).contains("GET").contains("HEAD"));
        assertThat(response.headers().firstValue("Access-Control-Max-Age")).hasValue("60");
    }

    // Pins WEB-E2E-SAMPLE-14.
    @Test
    void aPreflightForADisallowedOriginCarriesNoCorsHeaderButIsStillAnswered() throws Exception {
        startServer();

        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/items/7"))
                        .header("Origin", DISALLOWED_ORIGIN)
                        .header("Access-Control-Request-Method", "GET")
                        .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        assertThat(response.headers().firstValue("Access-Control-Allow-Methods")).isEmpty();
    }
}
