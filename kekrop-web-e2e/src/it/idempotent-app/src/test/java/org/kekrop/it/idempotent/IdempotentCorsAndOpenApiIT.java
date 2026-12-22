package org.kekrop.it.idempotent;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.document.ApiDocumentAssembler;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What a browser and an API reader see of an {@code @Idempotent} route: a CORS preflight that names
 * {@code Idempotency-Key} is admitted, and the merged OpenAPI document of the real generated fragments
 * documents the key header, the replay header and the idempotency codes.
 */
// Pins WEB-HANDLER-HEADERS-4
// Pins WEB-HANDLER-OPENAPI-20
// Pins WEB-HANDLER-OPENAPI-21
// Pins WEB-HANDLER-OPENAPI-22
class IdempotentCorsAndOpenApiIT extends IdempotentE2eSupport {

    @Test
    @DisplayName("a CORS preflight naming Idempotency-Key is admitted: the header is among the allowed ones")
    void aPreflightNamingTheKeyHeaderIsAdmitted() throws Exception {
        HttpResponse<String> response = client().send(HttpRequest.newBuilder(uri("/orders"))
                        .header("Origin", ORIGIN)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Idempotency-Key, Content-Type, X-User")
                        .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(header(response, "Access-Control-Allow-Origin")).isEqualTo(ORIGIN);
        assertThat(header(response, "Access-Control-Allow-Headers")).isNotNull()
                .satisfies(allowed -> assertThat(allowed.toLowerCase(Locale.ROOT)).contains("idempotency-key"));
    }

    private static JsonNode operation(String path, String verb) throws Exception {
        byte[] merged = ApiDocumentAssembler.assembleOpenApi(IdempotentCorsAndOpenApiIT.class.getClassLoader(),
                KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE, KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);
        return new ObjectMapper().readTree(merged).path("paths").path(path).path(verb);
    }

    private static JsonNode parameterNamed(JsonNode operation, String name) {
        for (JsonNode parameter : operation.path("parameters")) {
            if (name.equals(parameter.path("name").asText())) {
                return parameter;
            }
        }
        throw new AssertionError("no parameter " + name + " in " + operation);
    }

    @Test
    @DisplayName("the document lists Idempotency-Key as a required uuid header of POST /orders and an optional one "
            + "where required = false")
    void theDocumentListsTheKeyHeader() throws Exception {
        JsonNode required = parameterNamed(operation("/orders", "post"), "Idempotency-Key");
        JsonNode optional = parameterNamed(operation("/orders/optional", "post"), "Idempotency-Key");

        assertThat(required.path("in").asText()).isEqualTo("header");
        assertThat(required.path("required").asBoolean()).isTrue();
        assertThat(required.path("schema").path("format").asText()).isEqualTo("uuid");
        assertThat(optional.path("required").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("the document lists the optional Idempotent-Replayed header on the 201 response")
    void theDocumentListsTheReplayHeader() throws Exception {
        JsonNode replayed = operation("/orders", "post").path("responses").path("201").path("headers")
                .path("Idempotent-Replayed");

        assertThat(replayed.isMissingNode()).isFalse();
        assertThat(replayed.path("required").asBoolean()).isFalse();
        assertThat(replayed.path("schema").path("enum").get(0).asText()).isEqualTo("true");
    }

    @Test
    @DisplayName("the document lists the idempotency codes in the 400, 409, 422 and 500 responses")
    void theDocumentListsTheIdempotencyCodes() throws Exception {
        JsonNode responses = operation("/orders", "post").path("responses");

        assertThat(codes(responses, "400")).contains("INVALID_IDEMPOTENCY_KEY", "IDEMPOTENCY_KEY_REQUIRED");
        assertThat(codes(responses, "409")).contains("IDEMPOTENCY_KEY_IN_PROGRESS");
        assertThat(codes(responses, "422")).contains("IDEMPOTENCY_KEY_REUSED");
        assertThat(codes(responses, "500")).contains("IDEMPOTENCY_RESPONSE_SET_COOKIE");
    }

    @Test
    @DisplayName("the document of a route with requestFingerprint = false lists no IDEMPOTENCY_KEY_REUSED anywhere "
            + "(a 422 the route has for its body stays), and keeps the key header, the replay header and the "
            + "400, 409 and 500 codes")
    void theDocumentOfANoFingerprintRouteHasNoKeyReusedResponse() throws Exception {
        JsonNode operation = operation("/orders/unfingerprinted", "post");
        JsonNode responses = operation.path("responses");

        assertThat(codes(responses, "422")).doesNotContain("IDEMPOTENCY_KEY_REUSED");
        assertThat(operation.toString()).doesNotContain("IDEMPOTENCY_KEY_REUSED");
        assertThat(parameterNamed(operation, "Idempotency-Key").path("required").asBoolean()).isTrue();
        assertThat(responses.path("201").path("headers").path("Idempotent-Replayed").isMissingNode()).isFalse();
        assertThat(codes(responses, "400")).contains("INVALID_IDEMPOTENCY_KEY", "IDEMPOTENCY_KEY_REQUIRED");
        assertThat(codes(responses, "409")).contains("IDEMPOTENCY_KEY_IN_PROGRESS");
        assertThat(codes(responses, "500")).contains("IDEMPOTENCY_RESPONSE_SET_COOKIE");
    }

    @Test
    @DisplayName("the document of a route written with requestFingerprint = true still lists the 422 response "
            + "with IDEMPOTENCY_KEY_REUSED")
    void theDocumentOfAnExplicitTrueRouteListsTheKeyReusedResponse() throws Exception {
        JsonNode responses = operation("/orders/fingerprinted", "post").path("responses");

        assertThat(codes(responses, "422")).contains("IDEMPOTENCY_KEY_REUSED");
    }

    private static String codes(JsonNode responses, String status) {
        return responses.path(status).path("content").path("application/json").path("schema")
                .path("properties").path("code").path("enum").toString();
    }
}
