package org.kekrop.it.outcome;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An {@code @Idempotent} route that returns a refusal instead of throwing, over real HTTP against a real
 * PostgreSQL: the first call answers the refusal and stores it with the key record, a repeat with the same key
 * answers the same status and the same bytes without running the route, and a success of the same route is
 * stored and replayed as before.
 */
// Pins WEB-HANDLER-OUTCOME-1
// Pins WEB-HANDLER-OUTCOME-4
// Pins WEB-HANDLER-OUTCOME-5
// Pins WEB-HANDLER-OUTCOME-13
// Pins WEB-IDEMPOTENCY-EXECUTE-2
// Pins WEB-IDEMPOTENCY-EXECUTE-3
class OutcomeIdempotentReplayIT extends OutcomeE2eSupport {

    @Test
    @DisplayName("a refusal returned by an @Idempotent route answers 409 with its code and body, stores a key row "
            + "and is no replay")
    void theFirstCallAnswersTheRefusalAndStoresTheKey() throws Exception {
        HttpResponse<String> first = reserve("/slots/reserve", newKey(), Slots.TAKEN);

        assertThat(first.statusCode()).isEqualTo(409);
        assertThat(header(first, "Content-Type")).contains("application/problem+json");
        assertThat(jsonOf(first).path("status").asInt()).isEqualTo(409);
        assertThat(jsonOf(first).path("title").asText()).isEqualTo("Conflict");
        assertThat(jsonOf(first).path("code").asText()).isEqualTo("SLOT_TAKEN");
        assertThat(jsonOf(first).path("detail").asText()).isEqualTo("The slot taken is held by 7");
        assertThat(jsonOf(first).path("slot").asText()).isEqualTo("taken");
        assertThat(jsonOf(first).path("holder").asInt()).isEqualTo(7);
        assertThat(jsonOf(first).has("errors")).isFalse();
        assertThat(header(first, "Idempotent-Replayed")).as("a fresh run is not a replay").isNull();
        assertThat(Probes.RESERVE_RUNS.get()).isEqualTo(1);
        assertThat(count(KEY_TABLE)).as("the refusal is stored with its key record").isEqualTo(1);
    }

    @Test
    @DisplayName("a repeat with the same Idempotency-Key answers the same 409 with a byte-identical body and does "
            + "not run the route again")
    void aRepeatReplaysTheRefusalWithoutRunningTheRoute() throws Exception {
        String key = newKey();
        HttpResponse<String> first = reserve("/slots/reserve", key, Slots.TAKEN);

        HttpResponse<String> second = reserve("/slots/reserve", key, Slots.TAKEN);

        assertThat(second.statusCode()).isEqualTo(409);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(header(second, "Content-Type")).isEqualTo(header(first, "Content-Type"));
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(Probes.RESERVE_RUNS.get()).as("the replay does not run the route").isEqualTo(1);
        assertThat(count(KEY_TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("every further repeat is a replay too, and the other refusal of the route is its own record "
            + "with its own code")
    void everyRepeatIsAReplayAndTheOtherRefusalIsItsOwnRecord() throws Exception {
        String key = newKey();
        reserve("/slots/reserve", key, Slots.TAKEN);
        HttpResponse<String> second = reserve("/slots/reserve", key, Slots.TAKEN);

        HttpResponse<String> third = reserve("/slots/reserve", key, Slots.TAKEN);
        HttpResponse<String> closed = reserve("/slots/reserve", newKey(), Slots.CLOSED);

        assertThat(third.body()).isEqualTo(second.body());
        assertThat(header(third, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(Probes.RESERVE_RUNS.get()).isEqualTo(2);
        assertThat(closed.statusCode()).isEqualTo(409);
        assertThat(jsonOf(closed).path("code").asText()).isEqualTo("SLOT_CLOSED");
        assertThat(jsonOf(closed).path("reason").asText()).isEqualTo("the venue is closed");
        assertThat(count(KEY_TABLE)).isEqualTo(2);
    }

    @Test
    @DisplayName("a refusal answer carries no route header: it has the problem content type and nothing the route "
            + "attaches to a success")
    void aRefusalCarriesNoRouteHeader() throws Exception {
        HttpResponse<String> success = reserve("/slots/reserve", newKey(), "evening");
        HttpResponse<String> refusal = reserve("/slots/reserve", newKey(), Slots.TAKEN);

        assertThat(success.statusCode()).isEqualTo(201);
        assertThat(header(success, "Location")).isEqualTo("/slots/evening");
        assertThat(header(refusal, "Location")).isNull();
        assertThat(refusal.headers().allValues("Set-Cookie")).isEmpty();
    }

    @Test
    @DisplayName("the success of the same route is stored and replayed as before: 201, the body and the Location")
    void theSuccessOfTheSameRouteIsReplayedAsBefore() throws Exception {
        String key = newKey();
        HttpResponse<String> first = reserve("/slots/reserve", key, "evening");

        HttpResponse<String> second = reserve("/slots/reserve", key, "evening");

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(jsonOf(first).path("name").asText()).isEqualTo("evening");
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(header(second, "Location")).isEqualTo("/slots/evening");
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(Probes.RESERVE_RUNS.get()).isEqualTo(1);
    }
}
