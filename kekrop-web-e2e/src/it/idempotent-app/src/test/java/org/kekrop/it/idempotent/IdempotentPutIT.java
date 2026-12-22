package org.kekrop.it.idempotent;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A {@code @Put @Idempotent} route over real HTTP against a real PostgreSQL: the key is required, a repeated
 * key with the same request replays the first answer without running the route, a reused key with another
 * request is refused, and a retry of a conditional {@code PUT} whose {@code If-Match} went stale by the
 * first call's own success gets the stored success, not {@code 412}.
 */
// Pins WEB-HANDLER-IDEMPOTENT-1
// Pins WEB-HANDLER-IDEMPOTENT-5
// Pins WEB-HANDLER-IDEMPOTENT-7
// Pins WEB-HANDLER-IDEMPOTENT-9
// Pins WEB-E2E-IDEMPOTENT-3
class IdempotentPutIT extends IdempotentE2eSupport {

    /** Creates an order and answers its id; its tag is then {@code "v<id>-1"}. */
    private long createOrder(String name) throws Exception {
        return jsonOf(post("/orders", "alice", newKey(), orderJson(name))).path("id").asLong();
    }

    private static String versionOf(long id) {
        return single("SELECT version FROM " + Orders.TABLE + " WHERE id = " + id);
    }

    @Test
    @DisplayName("a @Put @Idempotent call with no key gets 400 IDEMPOTENCY_KEY_REQUIRED and changes nothing")
    void aMissingKeyOnAPutIsRefused() throws Exception {
        long id = createOrder("before");

        HttpResponse<String> response = put("/orders/" + id, null, null, Orders.tagOf(id, 1), orderJson("after"));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(codeOf(response)).isEqualTo("IDEMPOTENCY_KEY_REQUIRED");
        assertThat(single("SELECT name FROM " + Orders.TABLE + " WHERE id = " + id)).isEqualTo("before");
        assertThat(count(KEY_TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("a repeated key and body on a @Put replays the first answer with Idempotent-Replayed: true and "
            + "does not run the route again")
    void aRepeatedPutIsReplayed() throws Exception {
        long id = createOrder("before");
        String key = newKey();

        HttpResponse<String> first = put("/orders/" + id, null, key, Orders.tagOf(id, 1), orderJson("after"));
        HttpResponse<String> second = put("/orders/" + id, null, key, Orders.tagOf(id, 1), orderJson("after"));

        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(header(first, "Idempotent-Replayed")).isNull();
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(versionOf(id)).isEqualTo("2");
    }

    @Test
    @DisplayName("a reused key with another body on a @Put gets 422 IDEMPOTENCY_KEY_REUSED and runs nothing")
    void aReusedKeyWithAnotherBodyOnAPutIsRefused() throws Exception {
        long id = createOrder("before");
        String key = newKey();
        put("/orders/" + id, null, key, Orders.tagOf(id, 1), orderJson("after"));

        HttpResponse<String> reused = put("/orders/" + id, null, key, Orders.tagOf(id, 1), orderJson("other"));

        assertThat(reused.statusCode()).isEqualTo(422);
        assertThat(codeOf(reused)).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(single("SELECT name FROM " + Orders.TABLE + " WHERE id = " + id)).isEqualTo("after");
        assertThat(versionOf(id)).isEqualTo("2");
    }

    @Test
    @DisplayName("the stored record of a @Put carries the route id PUT /orders/{id}")
    void theRecordOfAPutCarriesTheRouteId() throws Exception {
        long id = createOrder("before");

        put("/orders/" + id, null, newKey(), Orders.tagOf(id, 1), orderJson("after"));

        assertThat(column("SELECT route FROM " + KEY_TABLE + " ORDER BY route"))
                .containsExactly("POST /orders", "PUT /orders/{id}");
    }

    // Pins WEB-E2E-IDEMPOTENT-3
    @Test
    @DisplayName("a retry of a @Put with the same key, body and now stale If-Match gets the replayed success, not "
            + "412, and the tag is bumped once; a new key with the stale If-Match gets 412")
    void aRetryWithAStaleIfMatchIsReplayedAndANewKeyGets412() throws Exception {
        long id = createOrder("before");
        String t1 = Orders.tagOf(id, 1);
        String key = newKey();

        HttpResponse<String> first = put("/orders/" + id, null, key, t1, orderJson("after"));
        HttpResponse<String> retry = put("/orders/" + id, null, key, t1, orderJson("after"));
        HttpResponse<String> otherKey = put("/orders/" + id, null, newKey(), t1, orderJson("after"));

        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(retry.statusCode()).as("the retry is the stored success, not 412").isEqualTo(200);
        assertThat(header(retry, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(retry.body()).isEqualTo(first.body());
        assertThat(versionOf(id)).as("the tag is bumped once").isEqualTo("2");
        assertThat(otherKey.statusCode()).isEqualTo(412);
        assertThat(header(otherKey, "Idempotent-Replayed")).isNull();
        assertThat(versionOf(id)).isEqualTo("2");
    }
}
