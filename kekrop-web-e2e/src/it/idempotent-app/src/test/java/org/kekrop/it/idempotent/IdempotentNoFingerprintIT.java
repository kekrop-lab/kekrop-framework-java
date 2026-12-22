package org.kekrop.it.idempotent;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An {@code @Idempotent} route with {@code requestFingerprint = false} over real HTTP against a real
 * PostgreSQL: a repeated key replays the first response whatever the body is, the record holds the constant
 * marker and nothing derived from the body, a multipart route is allowed, and a route with the default
 * (or the member written as {@code true}) still refuses a key reused with another body.
 */
// Pins WEB-IDEMPOTENT-1
// Pins WEB-HANDLER-IDEMPOTENT-13
// Pins WEB-HANDLER-IDEMPOTENT-16
// Pins WEB-HANDLER-IDEMPOTENT-17
class IdempotentNoFingerprintIT extends IdempotentE2eSupport {

    private static final @NotNull String MARKER_HEX = "00".repeat(32);
    private static final @NotNull String BOUNDARY = "KekropIdempotentBoundary";

    private static @NotNull String storedFingerprint(@NotNull String route) {
        return single("SELECT encode(request_fingerprint, 'hex') FROM " + KEY_TABLE
                + " WHERE route = '" + route + "'");
    }

    /** A {@code multipart/form-data} {@code POST} of one field and one file, with the key when given. */
    private @NotNull HttpResponse<String> upload(@NotNull String key, @NotNull String title,
                                                  @NotNull String fileName, @NotNull String content)
            throws Exception {
        String body = "--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"title\"\r\n\r\n"
                + title + "\r\n"
                + "--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n"
                + "Content-Type: text/plain\r\n\r\n"
                + content + "\r\n"
                + "--" + BOUNDARY + "--\r\n";
        HttpRequest request = request("/orders/upload", null, key)
                .setHeader("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
        return client().send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("with requestFingerprint = false one key with two different bodies creates one row: both answers "
            + "carry the first status and body, only the second carries Idempotent-Replayed: true, and no 422")
    void aRepeatedKeyWithAnotherBodyReplaysTheFirstResponse() throws Exception {
        String key = newKey();

        HttpResponse<String> first = post("/orders/unfingerprinted", null, key, orderJson("first"));
        HttpResponse<String> second = post("/orders/unfingerprinted", null, key, orderJson("other"));

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(jsonOf(second).path("name").asText()).isEqualTo("first");
        assertThat(header(first, "Idempotent-Replayed")).as("a fresh run is not a replay").isNull();
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(count(Orders.TABLE)).isEqualTo(1);
        assertThat(count(KEY_TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("with requestFingerprint = false a repeat with another query string replays too")
    void aRepeatedKeyWithAnotherTargetReplays() throws Exception {
        String key = newKey();
        post("/orders/unfingerprinted", null, key, orderJson("first"));

        HttpResponse<String> second = post("/orders/unfingerprinted?source=retry", null, key, orderJson("first"));

        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(count(Orders.TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("with requestFingerprint = false the stored request_fingerprint is the marker of 32 zero bytes, "
            + "not a value derived from the body")
    void theStoredFingerprintIsTheMarker() throws Exception {
        post("/orders/unfingerprinted", null, newKey(), orderJson("a-body-with-a-secret"));

        assertThat(storedFingerprint("POST /orders/unfingerprinted")).isEqualTo(MARKER_HEX);
    }

    @Test
    @DisplayName("with requestFingerprint = false the malformed-key and missing-key refusals are unchanged: 400")
    void theKeyChecksAreUnchanged() throws Exception {
        HttpResponse<String> malformed = post("/orders/unfingerprinted", null, "not-a-uuid", orderJson("x"));
        HttpResponse<String> missing = post("/orders/unfingerprinted", null, null, orderJson("x"));

        assertThat(malformed.statusCode()).isEqualTo(400);
        assertThat(codeOf(malformed)).isEqualTo("INVALID_IDEMPOTENCY_KEY");
        assertThat(missing.statusCode()).isEqualTo(400);
        assertThat(codeOf(missing)).isEqualTo("IDEMPOTENCY_KEY_REQUIRED");
        assertThat(count(Orders.TABLE)).isZero();
    }

    @Test
    @DisplayName("a multipart route with requestFingerprint = false replays a same-key repeat: one row, the first "
            + "answer again, Idempotent-Replayed: true on the second")
    void aMultipartRouteReplaysASameKeyRepeat() throws Exception {
        String key = newKey();

        HttpResponse<String> first = upload(key, "report", "a.txt", "the file's content");
        HttpResponse<String> second = upload(key, "report", "a.txt", "the file's content");

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(jsonOf(first).path("name").asText()).isEqualTo("report:a.txt");
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(header(first, "Idempotent-Replayed")).isNull();
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(count(Orders.TABLE)).isEqualTo(1);
        assertThat(storedFingerprint("POST /orders/upload")).isEqualTo(MARKER_HEX);
    }

    @Test
    @DisplayName("a multipart route with requestFingerprint = false replays a same-key repeat with another upload "
            + "too: the first answer, no second row, no 422")
    void aMultipartRouteReplaysAnotherUploadUnderTheSameKey() throws Exception {
        String key = newKey();
        HttpResponse<String> first = upload(key, "report", "a.txt", "the file's content");

        HttpResponse<String> second = upload(key, "other", "b.txt", "another content");

        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(header(second, "Idempotent-Replayed")).isEqualTo("true");
        assertThat(count(Orders.TABLE)).isEqualTo(1);
    }

    @Test
    @DisplayName("a route with the default fingerprint still answers a different body under one key with 422 "
            + "IDEMPOTENCY_KEY_REUSED, and stores a digest, not the marker")
    void theDefaultRouteStillRefusesAnotherBody() throws Exception {
        String key = newKey();
        post("/orders/shared", null, key, orderJson("first"));

        HttpResponse<String> reused = post("/orders/shared", null, key, orderJson("other"));

        assertThat(reused.statusCode()).isEqualTo(422);
        assertThat(codeOf(reused)).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(header(reused, "Idempotent-Replayed")).isNull();
        assertThat(count(Orders.TABLE)).isEqualTo(1);
        assertThat(storedFingerprint("POST /orders/shared")).hasSize(64).isNotEqualTo(MARKER_HEX);
    }

    @Test
    @DisplayName("a route written with requestFingerprint = true answers a different body under one key with 422 "
            + "IDEMPOTENCY_KEY_REUSED")
    void anExplicitTrueRouteRefusesAnotherBody() throws Exception {
        String key = newKey();
        post("/orders/fingerprinted", null, key, orderJson("first"));

        HttpResponse<String> reused = post("/orders/fingerprinted", null, key, orderJson("other"));

        assertThat(reused.statusCode()).isEqualTo(422);
        assertThat(codeOf(reused)).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(count(Orders.TABLE)).isEqualTo(1);
        assertThat(storedFingerprint("POST /orders/fingerprinted")).hasSize(64).isNotEqualTo(MARKER_HEX);
    }
}
