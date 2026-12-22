package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real-HTTP oracle for the OpenAPI description of a {@code DownloadFile} route
 * ({@link FileController}): the document served at {@link KekropWeb#OPENAPI_DOCUMENT_PATH} shows the success
 * response of {@code GET /files/photo} under the media types of its {@code @DownloadType} in the declared order,
 * and that of {@code GET /files/download}, which has none, under {@code application/octet-stream}; both are
 * binary, with no JSON content and no {@code DownloadFile} schema.
 */
class FileDownloadOpenApiIT {

    private static final @NotNull String JSON_CONTENT = "application/json";

    private @Nullable KekropWeb web;
    private final @NotNull HttpClient httpClient = HttpClient.newHttpClient();

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    // Pins WEB-E2E-SAMPLE-33.
    /** The route that carries the annotation: its media types, in the order the annotation names them. */
    @Test
    void aFileRouteWithTheAnnotationIsDocumentedUnderItsMediaTypesInDeclaredOrder() throws Exception {
        JsonNode content = successContent("/files/photo");

        assertThat(keysOf(content)).containsExactly("image/jpeg", "image/png");
        content.fields().forEachRemaining(entry -> assertBinaryOnly(entry.getKey(), entry.getValue()));
    }

    // Pins WEB-E2E-SAMPLE-33.
    /** The route without the annotation: the single default media type. */
    @Test
    void aFileRouteWithoutTheAnnotationIsDocumentedUnderOctetStreamAlone() throws Exception {
        JsonNode content = successContent("/files/download");

        assertThat(keysOf(content)).containsExactly("application/octet-stream");
        content.fields().forEachRemaining(entry -> assertBinaryOnly(entry.getKey(), entry.getValue()));
    }

    // Pins WEB-E2E-SAMPLE-33.
    /** Neither route has JSON content, and the document holds no schema of the file type. */
    @Test
    void theDocumentHasNoJsonContentOnTheFileRoutesAndNoDownloadFileSchema() throws Exception {
        JsonNode document = document();

        for (String path : List.of("/files/photo", "/files/download")) {
            assertThat(content(document, path).has(JSON_CONTENT))
                    .as("%s has no %s content", path, JSON_CONTENT)
                    .isFalse();
        }
        List<String> schemaNames = keysOf(document.path("components").path("schemas"));
        assertThat(schemaNames).noneMatch(name -> name.contains("DownloadFile"));
    }

    private @NotNull JsonNode successContent(@NotNull String path) throws Exception {
        return content(document(), path);
    }

    private static @NotNull JsonNode content(@NotNull JsonNode document, @NotNull String path) {
        JsonNode success = document.path("paths").path(path).path("get").path("responses").path("200");
        assertThat(success.isMissingNode()).as("a 200 response of GET %s", path).isFalse();
        JsonNode content = success.path("content");
        assertThat(content.isMissingNode()).as("the content of the 200 response of GET %s", path).isFalse();
        return content;
    }

    private static void assertBinaryOnly(@NotNull String mediaType, @NotNull JsonNode entry) {
        assertThat(keysOf(entry)).as("%s entry members", mediaType).containsExactly("schema");
        JsonNode schema = entry.path("schema");
        assertThat(keysOf(schema)).as("%s schema members", mediaType).containsExactlyInAnyOrder("type", "format");
        assertThat(schema.path("type").asText()).as("%s schema type", mediaType).isEqualTo("string");
        assertThat(schema.path("format").asText()).as("%s schema format", mediaType).isEqualTo("binary");
    }

    private static @NotNull List<String> keysOf(@NotNull JsonNode node) {
        List<String> keys = new ArrayList<>();
        node.fieldNames().forEachRemaining(keys::add);
        return keys;
    }

    private @NotNull JsonNode document() throws Exception {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).apiDocumentServedOverHttp(true).build());
        KekropWeb started = web;
        HttpResponse<String> response = httpClient.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + started.port() + KekropWeb.OPENAPI_DOCUMENT_PATH)).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        return new ObjectMapper().readTree(response.body());
    }
}
