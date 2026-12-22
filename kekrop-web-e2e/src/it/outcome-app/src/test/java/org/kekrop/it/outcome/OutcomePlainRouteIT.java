package org.kekrop.it.outcome;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A route returning {@code Outcome} without {@code @Idempotent}, over real HTTP: a refusal answers its own
 * status, code and body, the success path answers as before, and nothing is stored or replayed.
 */
// Pins WEB-HANDLER-OUTCOME-1
// Pins WEB-HANDLER-OUTCOME-3
// Pins WEB-HANDLER-OUTCOME-4
// Pins WEB-HANDLER-OUTCOME-5
class OutcomePlainRouteIT extends OutcomeE2eSupport {

    @Test
    @DisplayName("a refusal of a route without @Idempotent answers 409 with the code and the members of its record, "
            + "not the @Status of the route")
    void aRefusalAnswersItsOwnStatusCodeAndBody() throws Exception {
        HttpResponse<String> response = reserve("/slots/book", null, Slots.TAKEN);

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(header(response, "Content-Type")).contains("application/problem+json");
        assertThat(jsonOf(response).path("code").asText()).isEqualTo("SLOT_TAKEN");
        assertThat(jsonOf(response).path("slot").asText()).isEqualTo("taken");
        assertThat(jsonOf(response).path("holder").asInt()).isEqualTo(7);
        assertThat(header(response, "Location")).isNull();
    }

    @Test
    @DisplayName("the success path of the same route still answers 201 with the body and the headers of its response")
    void theSuccessPathAnswersAsBefore() throws Exception {
        HttpResponse<String> response = reserve("/slots/book", null, "evening");

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(jsonOf(response).path("name").asText()).isEqualTo("evening");
        assertThat(header(response, "Location")).isEqualTo("/slots/evening");
    }

    @Test
    @DisplayName("a route without @Idempotent stores nothing: a repeated refusal runs the route again")
    void aRepeatedRefusalRunsTheRouteAgain() throws Exception {
        HttpResponse<String> first = reserve("/slots/book", null, Slots.CLOSED);
        HttpResponse<String> second = reserve("/slots/book", null, Slots.CLOSED);

        assertThat(first.statusCode()).isEqualTo(409);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(header(second, "Idempotent-Replayed")).isNull();
        assertThat(Probes.BOOK_RUNS.get()).isEqualTo(2);
        assertThat(count(KEY_TABLE)).isZero();
    }
}
