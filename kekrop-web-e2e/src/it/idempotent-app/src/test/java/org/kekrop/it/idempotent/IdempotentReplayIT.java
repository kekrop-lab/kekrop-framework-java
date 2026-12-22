package org.kekrop.it.idempotent;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A key, a request and a response over real HTTP against a real PostgreSQL: the second call with the same
 * key and the same request replays the first response and creates nothing; the same key with another
 * request is refused; two users with one key are two records.
 */
// Pins WEB-IDEMPOTENT-1
// Pins WEB-IDEMPOTENT-2
// Pins WEB-HANDLER-IDEMPOTENT-4
// Pins WEB-HANDLER-IDEMPOTENT-5
// Pins WEB-HANDLER-IDEMPOTENT-8
// Pins WEB-HANDLER-IDEMPOTENT-9
// Pins WEB-HANDLER-IDEMPOTENT-10
class IdempotentReplayIT extends IdempotentE2eSupport {

    @Test
    @DisplayName("two calls with one key and one body create one row; both answers carry the same status, body, "
            + "Location and ETag, and only the second carries Idempotent-Replayed: true")
    void aRepeatedCallReplaysTheFirstResponse() throws Exception {
        String key = newKey();

        HttpResponse<String> first = post("/orders", "alice", key, orderJson("first"));
        HttpResponse<String> second = post("/orders", "alice", key, orderJson("first"));

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(count(Orders.TABLE)).isEqualTo(1);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(header(first, "Location")).isNotNull().isEqualTo(header(second, "Location"));
        assertThat(header(first, "ETag")).isNotNull().isEqualTo(header(second, "ETag"));
        assertThat(header(first, "Content-Type")).isEqualTo(header(second, "Content-Type"));
        assertThat(header(first, "Idempotent-Replayed")).as("a fresh run is not a replay").isNull();
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
    }

    @Test
    @DisplayName("the response of a first call is what the route produced: the created row, 201, Location and ETag")
    void theFirstResponseIsTheRoutesOwn() throws Exception {
        HttpResponse<String> first = post("/orders", "alice", newKey(), orderJson("fresh"));

        assertThat(jsonOf(first).path("name").asText()).isEqualTo("fresh");
        long id = jsonOf(first).path("id").asLong();
        assertThat(header(first, "Location")).isEqualTo("/orders/" + id);
        assertThat(header(first, "ETag")).isEqualTo("\"v" + id + "\"");
    }

    @Test
    @DisplayName("a third call replays too, and the route still ran once")
    void everyRepeatIsAReplay() throws Exception {
        String key = newKey();

        post("/orders", "alice", key, orderJson("once"));
        HttpResponse<String> second = post("/orders", "alice", key, orderJson("once"));
        HttpResponse<String> third = post("/orders", "alice", key, orderJson("once"));

        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(header(third, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(third.body()).isEqualTo(second.body());
        assertThat(count(Orders.TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("the same key with a different body gets 422 IDEMPOTENCY_KEY_REUSED and creates nothing")
    void theSameKeyWithAnotherBodyIsRefused() throws Exception {
        String key = newKey();
        post("/orders", "alice", key, orderJson("first"));

        HttpResponse<String> reused = post("/orders", "alice", key, orderJson("other"));

        assertThat(reused.statusCode()).isEqualTo(422);
        assertThat(codeOf(reused)).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(count(Orders.TABLE)).isEqualTo(1);
        assertThat(header(reused, "Idempotent-Replayed")).isNull();
    }

    @Test
    @DisplayName("the fingerprint is over the raw body bytes: the same JSON with other whitespace is another request")
    void theRawBodyBytesAreFingerprinted() throws Exception {
        String key = newKey();
        post("/orders", "alice", key, "{\"name\":\"first\"}");

        HttpResponse<String> reformatted = post("/orders", "alice", key, "{ \"name\": \"first\" }");

        assertThat(reformatted.statusCode()).isEqualTo(422);
        assertThat(codeOf(reformatted)).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(count(Orders.TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("the fingerprint includes the request target: the same key and body with another query is refused")
    void theTargetIsFingerprinted() throws Exception {
        String key = newKey();
        post("/orders", "alice", key, orderJson("first"));

        HttpResponse<String> otherTarget = post("/orders?source=retry", "alice", key, orderJson("first"));

        assertThat(otherTarget.statusCode()).isEqualTo(422);
        assertThat(codeOf(otherTarget)).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(count(Orders.TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("a different authenticated user with the same key creates a second row, not a replay")
    void anotherUserWithTheSameKeyIsAnotherRecord() throws Exception {
        String key = newKey();

        HttpResponse<String> alice = post("/orders", "alice", key, orderJson("shared-name"));
        HttpResponse<String> bob = post("/orders", "bob", key, orderJson("shared-name"));

        assertThat(alice.statusCode()).isEqualTo(201);
        assertThat(bob.statusCode()).isEqualTo(201);
        assertThat(header(bob, "Idempotent-Replayed")).isNull();
        assertThat(jsonOf(bob).path("id").asLong()).isNotEqualTo(jsonOf(alice).path("id").asLong());
        assertThat(count(Orders.TABLE)).isEqualTo(2);
        assertThat(column("SELECT scope FROM " + KEY_TABLE + " ORDER BY scope"))
                .containsExactly("user:alice", "user:bob");
    }

    @Test
    @DisplayName("a route with no scope-producing interceptor has the route itself as scope: two callers with one "
            + "key and one request meet one record")
    void aRouteWithoutAScopeInterceptorSharesItsKeys() throws Exception {
        String key = newKey();

        HttpResponse<String> first = post("/orders/shared", "alice", key, orderJson("shared"));
        HttpResponse<String> second = post("/orders/shared", "bob", key, orderJson("shared"));

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(count(Orders.TABLE)).isEqualTo(1);
        assertThat(single("SELECT scope FROM " + KEY_TABLE)).isEqualTo("POST /orders/shared");
    }

    @Test
    @DisplayName("the stored record carries the route id as declared, the verb, one space and the path template")
    void theRecordCarriesTheRouteId() throws Exception {
        post("/orders", "alice", newKey(), orderJson("routed"));
        HttpResponse<String> created = post("/orders/shared", "alice", newKey(), orderJson("routed"));
        long id = jsonOf(created).path("id").asLong();

        patch("/orders/" + id, "alice", newKey(), orderJson("renamed"));

        assertThat(column("SELECT route FROM " + KEY_TABLE + " ORDER BY route"))
                .containsExactly("PATCH /orders/{id}", "POST /orders", "POST /orders/shared");
    }

    @Test
    @DisplayName("the keep defaults to 24 hours and a keep of PT1H keeps the record for one hour")
    void theKeepIsRecorded() throws Exception {
        post("/orders", "alice", newKey(), orderJson("default-keep"));
        post("/orders/short", "alice", newKey(), orderJson("short-keep"));

        double defaultHours = Double.parseDouble(single("SELECT extract(epoch FROM (keep_until - created_at)) / 3600 "
                + "FROM " + KEY_TABLE + " WHERE route = 'POST /orders'"));
        double shortHours = Double.parseDouble(single("SELECT extract(epoch FROM (keep_until - created_at)) / 3600 "
                + "FROM " + KEY_TABLE + " WHERE route = 'POST /orders/short'"));

        assertThat(defaultHours).isBetween(23.99, 24.01);
        assertThat(shortHours).isBetween(0.99, 1.01);
    }

    @Test
    @DisplayName("a @Patch route is idempotent too: the second call with one key replays and changes nothing again")
    void aPatchRouteIsReplayed() throws Exception {
        HttpResponse<String> created = post("/orders", "alice", newKey(), orderJson("before"));
        long id = jsonOf(created).path("id").asLong();
        String key = newKey();

        HttpResponse<String> first = patch("/orders/" + id, "alice", key, orderJson("after"));
        HttpResponse<String> second = patch("/orders/" + id, "alice", key, orderJson("after"));

        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(header(first, "Idempotent-Replayed")).isNull();
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(single("SELECT name FROM " + Orders.TABLE + " WHERE id = " + id)).isEqualTo("after");
    }

    @Test
    @DisplayName("the key is matched per route: one key on two routes of one user is two records")
    void theKeyIsScopedToTheRoute() throws Exception {
        String key = newKey();

        HttpResponse<String> first = post("/orders", "alice", key, orderJson("same"));
        HttpResponse<String> other = post("/orders/short", "alice", key, orderJson("same"));

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(other.statusCode()).isEqualTo(201);
        assertThat(header(other, "Idempotent-Replayed")).isNull();
        assertThat(count(Orders.TABLE)).isEqualTo(2);
    }
}
