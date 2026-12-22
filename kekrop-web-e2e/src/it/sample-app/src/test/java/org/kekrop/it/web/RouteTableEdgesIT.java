package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The route-table edge-case oracle: an unregistered path is a {@code 404} with an RFC 7807
 * body, a registered path hit with the wrong verb is a {@code 405} carrying {@code Allow}, {@code
 * OPTIONS} is answered automatically from the route table, and {@code HEAD} is served automatically
 * from the matching {@code GET} route with no body. The {@code 404} and {@code 405} additionally prove
 * {@code ProblemDetails}'s own fixed {@code NOT_FOUND}/{@code METHOD_NOT_ALLOWED} codes end to end
 * - neither path is ever a thrown exception, so neither is covered by {@code
 * ItemRoutingIT}'s own {@code @ErrorCode} coverage.
 */
class RouteTableEdgesIT {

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

    // Pins WEB-E2E-SAMPLE-14.
    @Test
    void anUnregisteredPathIsA404WithAProblemBody() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/no-such-route")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        assertThat(response.body()).contains("\"status\":404");
        assertThat(ProblemBodies.code(response.body())).isEqualTo("NOT_FOUND");
        assertThat(ProblemBodies.hasErrors(response.body())).isFalse();
    }

    // Pins WEB-E2E-SAMPLE-14.
    @Test
    void aRegisteredPathWithTheWrongVerbIsA405CarryingAllow() throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri("/items/7")).method("DELETE", HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(405);
        List<String> allow = response.headers().allValues("Allow");
        assertThat(allow).hasSize(1);
        assertThat(allow.get(0)).contains("GET").contains("HEAD");
        assertThat(ProblemBodies.code(response.body())).isEqualTo("METHOD_NOT_ALLOWED");
        assertThat(ProblemBodies.hasErrors(response.body())).isFalse();
    }

    // Pins WEB-E2E-SAMPLE-14.
    @Test
    void optionsIsAnsweredAutomaticallyFromTheRouteTable() throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri("/items/7")).method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.headers().firstValue("Allow")).hasValueSatisfying(
                value -> assertThat(value).contains("GET").contains("HEAD"));
        assertThat(response.body()).isEmpty();
    }

    // Pins WEB-E2E-SAMPLE-14.
    @Test
    void headIsServedAutomaticallyFromGetWithNoBody() throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri("/items/7")).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEmpty();
    }
}
