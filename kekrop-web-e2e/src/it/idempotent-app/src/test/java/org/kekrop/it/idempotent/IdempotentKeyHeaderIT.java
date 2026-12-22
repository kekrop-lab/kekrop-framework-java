package org.kekrop.it.idempotent;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The {@code Idempotency-Key} header over real HTTP: only a UUID of version 4 is a key, a missing key is
 * refused by default and tolerated with {@code required = false}, and the interceptors answer before any key
 * refusal.
 */
// Pins WEB-HANDLER-IDEMPOTENT-6
// Pins WEB-HANDLER-IDEMPOTENT-7
// Pins WEB-HANDLER-IDEMPOTENT-12
class IdempotentKeyHeaderIT extends IdempotentE2eSupport {

    private static final String V1_KEY = "c232ab00-9414-11ec-b3c8-9e6bdeced846";

    @Test
    @DisplayName("a version 1 UUID gets 400 INVALID_IDEMPOTENCY_KEY and creates nothing")
    void aVersionOneUuidIsRefused() throws Exception {
        HttpResponse<String> response = post("/orders", "alice", V1_KEY, orderJson("v1"));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(codeOf(response)).isEqualTo("INVALID_IDEMPOTENCY_KEY");
        assertThat(count(Orders.TABLE)).isZero();
        assertThat(count(KEY_TABLE)).isZero();
    }

    @Test
    @DisplayName("a text that is no UUID gets 400 INVALID_IDEMPOTENCY_KEY and creates nothing")
    void aNonUuidIsRefused() throws Exception {
        HttpResponse<String> response = post("/orders", "alice", "not-a-uuid", orderJson("text"));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(codeOf(response)).isEqualTo("INVALID_IDEMPOTENCY_KEY");
        assertThat(count(Orders.TABLE)).isZero();
    }

    @Test
    @DisplayName("a missing key gets 400 IDEMPOTENCY_KEY_REQUIRED on a route with the default required")
    void aMissingKeyIsRefusedByDefault() throws Exception {
        HttpResponse<String> response = post("/orders", "alice", null, orderJson("keyless"));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(codeOf(response)).isEqualTo("IDEMPOTENCY_KEY_REQUIRED");
        assertThat(count(Orders.TABLE)).isZero();
    }

    @Test
    @DisplayName("with required = false a missing key runs the route as without @Idempotent: a row, no replay "
            + "header, no record")
    void aMissingKeyRunsTheRouteWhenOptional() throws Exception {
        HttpResponse<String> first = post("/orders/optional", null, null, orderJson("keyless"));
        HttpResponse<String> second = post("/orders/optional", null, null, orderJson("keyless"));

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(header(first, "Idempotent-Replayed")).isNull();
        assertThat(header(second, "Idempotent-Replayed")).isNull();
        assertThat(count(Orders.TABLE)).as("without a key every call runs the route").isEqualTo(2);
        assertThat(count(KEY_TABLE)).isZero();
    }

    @Test
    @DisplayName("with required = false a malformed key is still refused with 400 INVALID_IDEMPOTENCY_KEY")
    void aMalformedKeyIsRefusedWhenOptional() throws Exception {
        HttpResponse<String> response = post("/orders/optional", null, "not-a-uuid", orderJson("bad"));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(codeOf(response)).isEqualTo("INVALID_IDEMPOTENCY_KEY");
        assertThat(count(Orders.TABLE)).isZero();
    }

    @Test
    @DisplayName("with required = false a valid key is honoured: the repeat is a replay")
    void aValidKeyIsHonouredWhenOptional() throws Exception {
        String key = newKey();

        post("/orders/optional", null, key, orderJson("optional"));
        HttpResponse<String> second = post("/orders/optional", null, key, orderJson("optional"));

        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(count(Orders.TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("a key in upper case is a valid key: the repeat is a replay")
    void anUpperCaseKeyIsAccepted() throws Exception {
        String key = newKey().toUpperCase();

        HttpResponse<String> first = post("/orders", "alice", key, orderJson("upper"));
        HttpResponse<String> second = post("/orders", "alice", key, orderJson("upper"));

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(count(Orders.TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("an unauthenticated request meets the interceptor's 401, never a 400 about its key")
    void theInterceptorAnswersBeforeTheKeyChecks() throws Exception {
        HttpResponse<String> malformed = post("/orders", null, "not-a-uuid", orderJson("anon"));
        HttpResponse<String> missing = post("/orders", null, null, orderJson("anon"));

        assertThat(malformed.statusCode()).isEqualTo(401);
        assertThat(missing.statusCode()).isEqualTo(401);
        assertThat(count(Orders.TABLE)).isZero();
        assertThat(count(KEY_TABLE)).isZero();
    }
}
