package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import com.fasterxml.jackson.databind.JsonNode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The strict-body oracle over a real generated dispatcher and a live server: a {@code PATCH} whose body type is
 * {@code @StrictBody} refuses a member the type does not declare as the one {@code 422 INVALID_BODY} naming it
 * {@code UNKNOWN_MEMBER}, and the route does not run.
 */
class StrictBodyIT {

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
        StrictBodyController.INVOCATIONS.set(0);
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull HttpResponse<String> patch(@NotNull String rawBody) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + "/strict/characters"))
                        .header("Content-Type", "application/json")
                        .method("PATCH", HttpRequest.BodyPublishers.ofString(rawBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    // Pins WEB-HANDLER-STRICTBODY-1, WEB-HANDLER-STRICTBODY-2, WEB-HANDLER-STRICTBODY-3.
    @Test
    void aMisspelledMemberOfAStrictBodyIsA422UnknownMemberAndTheRouteDoesNotRun() throws Exception {
        HttpResponse<String> response = patch("{\"nmae\": \"Elf\"}");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        assertThat(ProblemBodies.code(response.body())).isEqualTo("INVALID_BODY");
        JsonNode errors = ProblemBodies.errors(response.body());
        assertThat(errors).hasSize(1);
        assertThat(errors.get(0).get("code").asText()).isEqualTo("UNKNOWN_MEMBER");
        assertThat(errors.get(0).get("field").asText()).isEqualTo("nmae");
        assertThat(StrictBodyController.INVOCATIONS.get()).isZero();
    }

    // Pins WEB-HANDLER-STRICTBODY-1.
    @Test
    void aStrictBodyWithOnlyDeclaredMembersReachesTheRoute() throws Exception {
        HttpResponse<String> response = patch("{\"name\": \"Elf\"}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("patched:Elf");
        assertThat(StrictBodyController.INVOCATIONS.get()).isEqualTo(1);
    }

    // Pins WEB-HANDLER-STRICTBODY-3.
    @Test
    void everyUnknownMemberOfAStrictBodyIsReportedInEncounterOrder() throws Exception {
        HttpResponse<String> response = patch("{\"zzz\": 1, \"name\": \"Elf\", \"aaa\": 2}");

        assertThat(response.statusCode()).isEqualTo(422);
        JsonNode errors = ProblemBodies.errors(response.body());
        assertThat(errors).hasSize(2);
        assertThat(errors.get(0).get("field").asText()).isEqualTo("zzz");
        assertThat(errors.get(1).get("field").asText()).isEqualTo("aaa");
        assertThat(StrictBodyController.INVOCATIONS.get()).isZero();
    }
}
