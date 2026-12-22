package org.kekrop.it.idempotent;

import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What a key does when the route does not answer cleanly: a route that throws stores nothing and a retry
 * runs it again, a route that sets a cookie is refused with 500, a key still in progress is refused with
 * 409, and a body over the route's cap never reaches the route.
 */
// Pins WEB-HANDLER-IDEMPOTENT-8
// Pins WEB-HANDLER-IDEMPOTENT-9
// Pins WEB-HANDLER-IDEMPOTENT-10
class IdempotentFailureIT extends IdempotentE2eSupport {

    @Test
    @DisplayName("a route that throws stores nothing, and a retry with the same key runs it again")
    void aThrowingRouteStoresNothingAndTheRetryRuns() throws Exception {
        String key = newKey();

        HttpResponse<String> failed = post("/orders/flaky", "alice", key, orderJson("flaky"));

        assertThat(failed.statusCode()).isEqualTo(500);
        assertThat(count(Orders.TABLE)).as("the row of the failed run is rolled back").isZero();
        assertThat(count(KEY_TABLE)).as("the claim of the key is rolled back").isZero();

        HttpResponse<String> retried = post("/orders/flaky", "alice", key, orderJson("flaky"));

        assertThat(retried.statusCode()).isEqualTo(201);
        assertThat(header(retried, "Idempotent-Replayed")).as("the retry ran the route, it is no replay").isNull();
        assertThat(count(Orders.TABLE)).isEqualTo(1);
        assertThat(Probes.FLAKY_RUNS.get()).isEqualTo(2);

        HttpResponse<String> replayed = post("/orders/flaky", "alice", key, orderJson("flaky"));

        assertThat(header(replayed, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(replayed.body()).isEqualTo(retried.body());
        assertThat(Probes.FLAKY_RUNS.get()).isEqualTo(2);
    }

    // Pins WEB-IDEMPOTENCY-EXECUTE-5
    // Pins WEB-HANDLER-OUTCOME-13
    @Test
    @DisplayName("a route that throws a @StatusCode exception answers its 409 CONFLICT, stores nothing and rolls "
            + "back, and a retry with the same key runs the route again; only a returned refusal is stored")
    void aThrownStatusCodeExceptionStillRollsBackAndTheRetryRuns() throws Exception {
        String key = newKey();

        HttpResponse<String> failed = post("/orders/conflicting", "alice", key, orderJson("conflicting"));

        assertThat(failed.statusCode()).isEqualTo(409);
        assertThat(codeOf(failed)).isEqualTo("CONFLICT");
        assertThat(count(Orders.TABLE)).as("the row of the failed run is rolled back").isZero();
        assertThat(count(KEY_TABLE)).as("the claim of the key is rolled back").isZero();

        HttpResponse<String> retried = post("/orders/conflicting", "alice", key, orderJson("conflicting"));

        assertThat(retried.statusCode()).isEqualTo(201);
        assertThat(header(retried, "Idempotent-Replayed")).as("the retry ran the route, it is no replay").isNull();
        assertThat(count(Orders.TABLE)).isEqualTo(1);
        assertThat(Probes.CONFLICT_RUNS.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("a route that sets a cookie gets 500 IDEMPOTENCY_RESPONSE_SET_COOKIE, creates nothing and "
            + "sends no cookie")
    void aRouteSettingACookieIsRefused() throws Exception {
        String key = newKey();

        HttpResponse<String> first = post("/orders/cookie", "alice", key, orderJson("cookie"));
        HttpResponse<String> second = post("/orders/cookie", "alice", key, orderJson("cookie"));

        assertThat(first.statusCode()).isEqualTo(500);
        assertThat(codeOf(first)).isEqualTo("IDEMPOTENCY_RESPONSE_SET_COOKIE");
        assertThat(first.headers().allValues("Set-Cookie")).isEmpty();
        assertThat(first.body()).doesNotContain("s-cookie");
        assertThat(second.statusCode()).as("nothing was stored, so the retry is refused again").isEqualTo(500);
        assertThat(count(Orders.TABLE)).isZero();
        assertThat(count(KEY_TABLE)).isZero();
    }

    @Test
    @DisplayName("a repeat while the first call still runs waits for the lock timeout and gets 409 "
            + "IDEMPOTENCY_KEY_IN_PROGRESS; once the first finishes the repeat is a replay")
    void aKeyStillInProgressIsRefusedWith409() throws Exception {
        String key = newKey();
        CompletableFuture<HttpResponse<String>> running =
                CompletableFuture.supplyAsync(() -> sendQuietly("/orders/slow", key));
        assertThat(Probes.SLOW_STARTED.get().await(15, TimeUnit.SECONDS)).as("the first call started").isTrue();

        HttpResponse<String> concurrent = post("/orders/slow", "alice", key, orderJson("slow"));

        assertThat(concurrent.statusCode()).isEqualTo(409);
        assertThat(codeOf(concurrent)).isEqualTo("IDEMPOTENCY_KEY_IN_PROGRESS");
        assertThat(count(Orders.TABLE)).as("the first call has not committed yet").isZero();

        Probes.SLOW_RELEASE.get().countDown();
        HttpResponse<String> first = running.get(30, TimeUnit.SECONDS);
        assertThat(first.statusCode()).isEqualTo(201);
        HttpResponse<String> replay = post("/orders/slow", "alice", key, orderJson("slow"));
        assertThat(header(replay, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(replay.body()).isEqualTo(first.body());
        assertThat(count(Orders.TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("a body over the route's @MaxBodySize is refused with 413 before the route and the store")
    void aBodyOverTheCapNeverReachesTheRoute() throws Exception {
        String body = orderJson("x".repeat(200));

        HttpResponse<String> response = post("/orders/capped", "alice", newKey(), body);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(count(Orders.TABLE)).isZero();
        assertThat(count(KEY_TABLE)).isZero();
    }

    @Test
    @DisplayName("a body within the route's @MaxBodySize is read once, bound and stored: the route got the body")
    void aBodyWithinTheCapIsBoundFromTheSameBytes() throws Exception {
        HttpResponse<String> response = post("/orders/capped", "alice", newKey(), orderJson("fits"));

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(jsonOf(response).path("name").asText()).isEqualTo("fits");
        assertThat(single("SELECT name FROM " + Orders.TABLE)).isEqualTo("fits");
    }

    private HttpResponse<String> sendQuietly(String path, String key) {
        try {
            return post(path, "alice", key, orderJson("slow"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
