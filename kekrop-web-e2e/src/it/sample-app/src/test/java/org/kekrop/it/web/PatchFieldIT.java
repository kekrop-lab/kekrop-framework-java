package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real-HTTP oracle for a tri-state body member: a real generated dispatcher and a real started
 * {@link KekropWeb} let a live {@code PATCH} route tell a member that is absent, {@code null} and valued apart,
 * answer a wrong-typed value with {@code 422 INVALID_BODY} at the member, and serve an OpenAPI document that shows
 * every {@code PatchField} member as nullable and not required.
 */
class PatchFieldIT {

    private final @NotNull HttpClient client = HttpClient.newHttpClient();
    private final @NotNull ObjectMapper mapper = new ObjectMapper();
    private KekropWeb web;

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).apiDocumentServedOverHttp(true).build());
    }

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    private @NotNull HttpResponse<String> patch(@NotNull String rawBody) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + "/hero-changes"))
                        .header("Content-Type", "application/json")
                        .method("PATCH", HttpRequest.BodyPublishers.ofString(rawBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    // Pins WEB-HANDLER-PATCHFIELD-4, WEB-HANDLER-PATCHFIELD-5, WEB-HANDLER-BODYVALIDATION-2.
    @Test
    void anEmptyObjectIsAllAbsent() throws Exception {
        HttpResponse<String> response = patch("{}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(response.body()).asText()).isEqualTo("name=absent,title=absent,level=absent");
    }

    // Pins WEB-HANDLER-PATCHFIELD-4, WEB-HANDLER-BODYVALIDATION-6.
    @Test
    void aNullMemberIsClearedAndTheRestAreAbsent() throws Exception {
        HttpResponse<String> response = patch("{\"title\": null}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(response.body()).asText()).isEqualTo("name=absent,title=cleared,level=absent");
    }

    // Pins WEB-HANDLER-PATCHFIELD-5.
    @Test
    void aValuedMemberIsItsValueAndTheRestAreAbsent() throws Exception {
        HttpResponse<String> response = patch("{\"level\": 5}");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(response.body()).asText()).isEqualTo("name=absent,title=absent,level=5");
    }

    // Pins WEB-HANDLER-PATCHFIELD-5, WEB-HANDLER-PATCHFIELD-7.
    @Test
    void aWrongTypedValueIsA422InvalidValueAtTheMember() throws Exception {
        HttpResponse<String> response = patch("{\"level\": \"abc\"}");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(ProblemBodies.code(response.body())).isEqualTo("INVALID_BODY");
        JsonNode errors = ProblemBodies.errors(response.body());
        assertThat(errors).hasSize(1);
        assertThat(errors.get(0).get("code").asText()).isEqualTo("INVALID_VALUE");
        assertThat(errors.get(0).get("field").asText()).isEqualTo("level");
    }

    // Pins WEB-HANDLER-PATCHFIELD-6, WEB-HANDLER-RECORDS-11.
    @Test
    void theServedOpenApiShowsTheMembersNullableAndNotRequired() throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + KekropWeb.OPENAPI_DOCUMENT_PATH))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode root = mapper.readTree(response.body());
        JsonNode schemaNode = root.path("paths").path("/hero-changes").path("patch").path("requestBody")
                .path("content").path("application/json").path("schema");
        assertThat(schemaNode.isMissingNode()).as("the PATCH request schema").isFalse();
        JsonNode schema = resolve(root, schemaNode);
        assertThat(schema.has("required")).isFalse();
        for (String member : List.of("name", "title", "level")) {
            JsonNode anyOf = schema.path("properties").path(member).path("anyOf");
            assertThat(anyOf.size()).as("anyOf of %s", member).isEqualTo(2);
            assertThat(anyOf.get(1).toString()).isEqualTo("{\"type\":\"null\"}");
        }
        assertThat(schema.path("properties").path("level").path("anyOf").get(0).path("type").asText())
                .isEqualTo("integer");
        assertThat(schema.path("properties").path("name").path("anyOf").get(0).path("type").asText())
                .isEqualTo("string");
    }

    private static @NotNull JsonNode resolve(@NotNull JsonNode root, @NotNull JsonNode schema) {
        JsonNode ref = schema.get("$ref");
        if (ref == null) {
            return schema;
        }
        String prefix = "#/components/schemas/";
        assertThat(ref.asText()).startsWith(prefix);
        return root.path("components").path("schemas").path(ref.asText().substring(prefix.length()));
    }
}
