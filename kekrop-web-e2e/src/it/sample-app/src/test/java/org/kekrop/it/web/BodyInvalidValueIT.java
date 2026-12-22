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
 * The real-HTTP oracle for a body member of the wrong JSON type: a real generated dispatcher and a real started
 * {@link KekropWeb} answer {@code {"abilityScores": {"strength": "abc"}}} with the one {@code 422 INVALID_BODY}
 * entry {@code INVALID_VALUE} at {@code abilityScores.strength}, while a malformed body and a body of the wrong
 * top-level shape stay {@code 400}.
 */
class BodyInvalidValueIT {

    private final @NotNull HttpClient client = HttpClient.newHttpClient();
    private KekropWeb web;

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
    }

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    private @NotNull HttpResponse<String> post(@NotNull String rawBody) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + "/hero-sheets"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(rawBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12, WEB-HANDLER-BODYVALIDATION-4.
    @Test
    void aWrongTypedNestedMemberIsA422InvalidBodyWithOneInvalidValueEntryAndNeverReachesTheRoute() throws Exception {
        int before = HeroSheetController.INVOCATIONS.get();

        HttpResponse<String> response = post("{\"abilityScores\": {\"strength\": \"abc\"}}");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        assertThat(ProblemBodies.code(response.body())).isEqualTo("INVALID_BODY");
        JsonNode errors = ProblemBodies.errors(response.body());
        assertThat(errors).hasSize(1);
        assertThat(errors.get(0).get("code").asText()).isEqualTo("INVALID_VALUE");
        assertThat(errors.get(0).get("field").asText()).isEqualTo("abilityScores.strength");
        assertThat(errors.get(0).has("in")).isFalse();
        assertThat(HeroSheetController.INVOCATIONS.get()).isEqualTo(before);
    }

    // Pins WEB-HANDLER-BODYVALIDATION-12.
    @Test
    void aNestedRecordOfTheWrongShapeIsA422InvalidValueAtItsOwnPath() throws Exception {
        HttpResponse<String> response = post("{\"abilityScores\": \"x\"}");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(ProblemBodies.code(response.body())).isEqualTo("INVALID_BODY");
        JsonNode errors = ProblemBodies.errors(response.body());
        assertThat(errors).hasSize(1);
        assertThat(errors.get(0).get("code").asText()).isEqualTo("INVALID_VALUE");
        assertThat(errors.get(0).get("field").asText()).isEqualTo("abilityScores");
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-5.
    @Test
    void aMalformedBodyAndATopLevelBodyOfTheWrongShapeStayA400() throws Exception {
        HttpResponse<String> malformed = post("{\"abilityScores\": {\"strength\": ");
        HttpResponse<String> array = post("[]");

        assertThat(malformed.statusCode()).isEqualTo(400);
        assertThat(array.statusCode()).isEqualTo(400);
        assertThat(ProblemBodies.code(malformed.body())).isEqualTo("MALFORMED_REQUEST");
        assertThat(ProblemBodies.code(array.body())).isEqualTo("MALFORMED_REQUEST");
    }

    // Guard: WEB-HANDLER-BODYVALIDATION-12.
    @Test
    void aValidBodyAndAnEmptyBodyObjectReachTheRoute() throws Exception {
        HttpResponse<String> valid = post("{\"abilityScores\": {\"strength\": 14}}");
        HttpResponse<String> empty = post("{}");

        assertThat(valid.statusCode()).isEqualTo(200);
        assertThat(valid.body()).contains("14");
        assertThat(empty.statusCode()).isEqualTo(200);
    }
}
