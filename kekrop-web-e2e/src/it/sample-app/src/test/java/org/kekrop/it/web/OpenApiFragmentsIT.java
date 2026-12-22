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
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.document.ApiDocumentAssembler;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The API-description-fragment oracle: {@code kekrop-web-handler} writes one OpenAPI
 * fragment per (controller x verb) under {@code META-INF/kekrop/openapi/} at build time;
 * the first two tests below assert on the MERGED result {@link ApiDocumentAssembler}
 * produces from every fragment this sample application's controllers generated, in process — never on a
 * single fragment file, never duplicating the generator tests; no
 * server is started for either of them. The THIRD test starts a real
 * {@link KekropWeb} instance and fetches {@link KekropWeb#OPENAPI_DOCUMENT_PATH} over real HTTP instead
 * — the one thing "served" actually means, and a materially different code path (routing, content
 * negotiation, wire serialization) from calling the assembler in process.
 */
class OpenApiFragmentsIT {

    // Pins WEB-E2E-SAMPLE-12.
    @Test
    void theMergedDocumentContainsEveryControllerAndVerbThisSampleAppDeclares() throws Exception {
        byte[] merged = ApiDocumentAssembler.assembleOpenApi(getClass().getClassLoader(), KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE,
                KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);

        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(merged);
        JsonNode paths = root.get("paths");
        assertThat(paths).isNotNull();

        // ItemController: two verbs on the SAME controller (@Get and @Post), each contributing its own
        // fragment - the merged document must carry both, proving fragments from one controller merge
        // correctly, not only fragments across different controllers.
        assertThat(paths.has("/items")).isTrue();
        assertThat(paths.get("/items").has("get")).isTrue();
        assertThat(paths.get("/items").has("post")).isTrue();
        assertThat(paths.has("/items/{id}")).isTrue();
        assertThat(paths.get("/items/{id}").has("get")).isTrue();
        assertThat(paths.has("/items/{id}/echo")).isTrue();

        // FileController and SecureController: fragments from DIFFERENT controllers merging into the
        // same document.
        assertThat(paths.has("/files/upload")).isTrue();
        assertThat(paths.get("/files/upload").has("post")).isTrue();
        assertThat(paths.has("/files/download")).isTrue();
        assertThat(paths.has("/secure/whoami")).isTrue();
        assertThat(paths.get("/secure/whoami").has("get")).isTrue();
    }

    // Pins WEB-E2E-SAMPLE-12.
    /**
     * The {@code code}/{@code errors} members of the error schema, with their
     * per-response mechanically-derived {@code code} enum (WEB-HANDLER-ERRORSCHEMA-3),
     * proven here against this sample app's REAL merged
     * document rather than {@code OpenApiFragmentGeneratorTest}'s own hand-built model fixtures — a distinct oracle from {@code theMergedDocumentContainsEveryControllerAndVerbThisSampleAppDeclares}'s
     * own path/verb coverage.
     */
    @Test
    void theMergedDocumentDocumentsMachineReadableCodesOnErrorResponses() throws Exception {
        byte[] merged = ApiDocumentAssembler.assembleOpenApi(getClass().getClassLoader(), KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE,
                KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);

        ObjectMapper mapper = new ObjectMapper();
        JsonNode paths = mapper.readTree(merged).get("paths");

        // GET /items/{id}: KekropNotFoundException's own @ErrorCode("NOT_FOUND") is the only throwable
        // this route maps to 404 - the derived enum names exactly it, and a non-5xx response still
        // documents "errors" even though nothing here ever populates it.
        JsonNode notFoundSchema = errorSchema(paths, "/items/{id}", "get", "404");
        assertThat(codeEnum(notFoundSchema)).containsExactly("NOT_FOUND");
        assertThat(notFoundSchema.get("properties").has("errors")).isTrue();

        // POST /items: DuplicateItemNameException's own @ErrorCode("DUPLICATE_ITEM_NAME"), closer than
        // KekropConflictException's inherited "CONFLICT" would be (RouteTableBuilder#resolveErrorCode's
        // closest-annotation-wins walk, reused unchanged by this generator,
        // WEB-HANDLER-ERRORCODES-1/WEB-HANDLER-ERRORSCHEMA-3), AND ReservedItemNameException's own
        // @ErrorCode("RESERVED_ITEM_NAME") - a second, differently-coded 409 declared on this SAME route. The enum is a TreeSet
        // (alphabetical), so DUPLICATE_ITEM_NAME sorts before RESERVED_ITEM_NAME.
        JsonNode conflictSchema = errorSchema(paths, "/items", "post", "409");
        assertThat(codeEnum(conflictSchema)).containsExactly("DUPLICATE_ITEM_NAME", "RESERVED_ITEM_NAME");
        assertThat(conflictSchema.get("properties").has("errors")).isTrue();

        // POST /items/passwords: PasswordRejectedException's own @ErrorCode("PASSWORD_REJECTED") .
        JsonNode passwordSchema = errorSchema(paths, "/items/passwords", "post", "422");
        // The route also takes a JSON DTO @Body, which can now answer 422 INVALID_BODY
        // (WEB-HANDLER-FAILURECODES-4); the enum is sorted, so INVALID_BODY comes first.
        assertThat(codeEnum(passwordSchema)).containsExactly("INVALID_BODY", "PASSWORD_REJECTED");
        assertThat(passwordSchema.get("properties").has("errors")).isTrue();
    }

    // Pins WEB-E2E-SAMPLE-13.
    /**
     * The merge/derivation mechanism proven above must also be
     * observable on the document {@code KekropWeb} itself actually serves — {@code
     * OpenApiFragmentsIT}'s own first two tests never start a server at all.
     */
    @Test
    void theServedOpenApiDocumentCarriesTheIdenticalErrorSchema() throws Exception {
        KekropWebConfig config = KekropWebConfig.builder().port(0).apiDocumentServedOverHttp(true).build();
        KekropWeb web = KekropWeb.start(config);
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + KekropWeb.OPENAPI_DOCUMENT_PATH)).build(),
                    HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).isEqualTo(200);
            JsonNode paths = new ObjectMapper().readTree(response.body()).get("paths");
            JsonNode conflictSchema = errorSchema(paths, "/items", "post", "409");
            assertThat(codeEnum(conflictSchema)).containsExactly("DUPLICATE_ITEM_NAME", "RESERVED_ITEM_NAME");
            assertThat(conflictSchema.get("properties").has("errors")).isTrue();
        } finally {
            web.close();
        }
    }

    private static @NotNull JsonNode errorSchema(@NotNull JsonNode paths, @NotNull String path,
                                                  @NotNull String verb, @NotNull String status) {
        JsonNode schema = paths.path(path).path(verb).path("responses").path(status)
                .path("content").path("application/json").path("schema");
        assertThat(schema.isMissingNode()).as("no error schema at %s %s -> %s", verb, path, status).isFalse();
        return schema;
    }

    private static @NotNull List<String> codeEnum(@NotNull JsonNode errorSchema) {
        List<String> values = new ArrayList<>();
        for (JsonNode value : errorSchema.get("properties").get("code").get("enum")) {
            values.add(value.asText());
        }
        return values;
    }
}
