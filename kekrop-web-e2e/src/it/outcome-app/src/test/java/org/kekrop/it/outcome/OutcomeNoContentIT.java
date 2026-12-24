package org.kekrop.it.outcome;

import java.net.http.HttpResponse;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Routes returning {@code Outcome<Void, R>} over real HTTP against a real PostgreSQL: a success answers 204 with
 * no body and no {@code Content-Type}, a refusal its own problem, the served document has a 204 without content,
 * and an {@code @Idempotent} route stores and replays both.
 */
// Pins WEB-HANDLER-OUTCOME-20
// Pins WEB-HANDLER-OPENAPI-34
// Pins WEB-OUTCOME-5
class OutcomeNoContentIT extends OutcomeE2eSupport {

    @Test
    @DisplayName("a successful delete answers 204 with no body and no Content-Type")
    void aSuccessAnswers204WithoutBodyAndContentType() throws Exception {
        HttpResponse<String> response = delete("/slots/1");

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.body()).isEmpty();
        assertThat(header(response, "Content-Type")).isNull();
    }

    @Test
    @DisplayName("a success carrying a Response<Void> answers 204 with its header")
    void aSuccessWithAHeaderAnswersIt() throws Exception {
        HttpResponse<String> response = delete("/slots/7");

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(header(response, "X-Released")).isEqualTo("7");
        assertThat(header(response, "Content-Type")).isNull();
    }

    @Test
    @DisplayName("a refused delete answers 409 with the code and the typed members of its record")
    void aRefusalAnswersItsTypedMembers() throws Exception {
        HttpResponse<String> response = delete("/slots/13");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(header(response, "Content-Type")).contains("application/problem+json");
        assertThat(jsonOf(response).path("code").asText()).isEqualTo("SLOT_TAKEN");
        assertThat(jsonOf(response).path("slot").asText()).isEqualTo("13");
        assertThat(jsonOf(response).path("holder").asInt()).isEqualTo(7);
    }

    @Test
    @DisplayName("the served document lists a 204 without content and the 409 of the delete route")
    void theDocumentListsA204WithoutContent() throws Exception {
        JsonNode responses = servedOpenApi().path("paths").path("/slots/{id}").path("delete").path("responses");

        assertThat(responses.has("204")).isTrue();
        assertThat(responses.path("204").has("content")).isFalse();
        assertThat(responses.has("200")).isFalse();
        assertThat(responses.has("409")).isTrue();
    }

    @Test
    @DisplayName("the 204 of an @Idempotent route is stored and replayed with no body")
    void theNoContentAnswerIsReplayed() throws Exception {
        String key = newKey();
        HttpResponse<String> first = reserve("/slots/release", key, "evening");

        HttpResponse<String> second = reserve("/slots/release", key, "evening");

        assertThat(first.statusCode()).isEqualTo(204);
        assertThat(second.statusCode()).isEqualTo(204);
        assertThat(second.body()).isEmpty();
        assertThat(header(second, "Content-Type")).isNull();
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(Probes.RELEASE_RUNS.get()).isEqualTo(1);
        assertThat(count(KEY_TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("a refusal of the @Idempotent route without a success body is replayed byte for byte")
    void theRefusalIsReplayed() throws Exception {
        String key = newKey();
        HttpResponse<String> first = reserve("/slots/release", key, Slots.TAKEN);

        HttpResponse<String> second = reserve("/slots/release", key, Slots.TAKEN);

        assertThat(first.statusCode()).isEqualTo(409);
        assertThat(second.statusCode()).isEqualTo(409);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(Probes.RELEASE_RUNS.get()).isEqualTo(1);
    }
}
