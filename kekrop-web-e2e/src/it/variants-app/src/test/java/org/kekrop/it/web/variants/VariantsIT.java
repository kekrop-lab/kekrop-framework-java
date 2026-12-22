package org.kekrop.it.web.variants;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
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
 * The {@code @Variants} unions end to end, in the shape of a consumer whose sheet changes are a tagged union with a
 * nested union: the unions are woven by the real plugin and handler, and every assertion goes over HTTP against the
 * started server, including the OpenAPI document it serves.
 */
class VariantsIT {

    private static final @NotNull ObjectMapper MAPPER = new ObjectMapper();
    private static final @NotNull String CHANGE = "org.kekrop.it.web.variants.Change";
    private static final @NotNull String ITEM = "org.kekrop.it.web.variants.Item";
    private static final @NotNull String CHANGE_TAGS = "[\"set.strength\",\"set.name\",\"inventory.add\"]";

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).apiDocumentServedOverHttp(true).build());
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull HttpResponse<String> get(@NotNull String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private @NotNull HttpResponse<String> post(@NotNull String path, @NotNull String json) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    /** The records a {@code POST /changes/batch} answered, one per line of its string answer. */
    private @NotNull List<String> batch(@NotNull String json) throws Exception {
        HttpResponse<String> response = post("/changes/batch", json);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return List.of(MAPPER.readTree(response.body()).asText().strip().split("\n"));
    }

    /** Every {@code errors[]} entry as {@code code|field|allowed}, {@code allowed} as {@code -} when absent. */
    private static @NotNull List<String> renderedErrors(@NotNull String body) throws Exception {
        List<String> rendered = new ArrayList<>();
        for (JsonNode error : MAPPER.readTree(body).path("errors")) {
            JsonNode allowed = error.path("allowed");
            rendered.add(error.path("code").asText() + "|" + error.path("field").asText() + "|"
                    + (allowed.isMissingNode() ? "-" : allowed.toString()));
        }
        return rendered;
    }

    private static void assertInvalidBody(@NotNull HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(MAPPER.readTree(response.body()).path("code").asText()).isEqualTo("INVALID_BODY");
    }

    private @NotNull JsonNode openApi() throws Exception {
        HttpResponse<String> response = get(KekropWeb.OPENAPI_DOCUMENT_PATH);
        assertThat(response.statusCode()).isEqualTo(200);
        return MAPPER.readTree(response.body());
    }

    private static @NotNull List<String> refsOf(@NotNull JsonNode oneOf) {
        List<String> refs = new ArrayList<>();
        oneOf.forEach(entry -> refs.add(entry.path("$ref").asText()));
        return refs;
    }

    // Pins WEB-E2E-VARIANTS-2.
    @Test
    void eachVariantIsBoundToItsRecordWithTheTagFirstInTheObject() throws Exception {
        List<String> bound = batch("[{\"type\":\"set.strength\",\"value\":15},"
                + "{\"type\":\"set.name\",\"value\":\"Mira\"},"
                + "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"existing\",\"id\":\"rope\"}}]");

        assertThat(bound).containsExactly("SetStrength[value=15]", "SetName[value=Mira]",
                "InventoryAdd[item=ExistingItem[id=rope]]");
    }

    // Pins WEB-E2E-VARIANTS-2.
    @Test
    void eachVariantIsBoundToItsRecordWithTheTagLastInTheObject() throws Exception {
        List<String> bound = batch("[{\"value\":15,\"type\":\"set.strength\"},"
                + "{\"value\":\"Mira\",\"type\":\"set.name\"},"
                + "{\"item\":{\"id\":\"rope\",\"kind\":\"existing\"},\"type\":\"inventory.add\"}]");

        assertThat(bound).containsExactly("SetStrength[value=15]", "SetName[value=Mira]",
                "InventoryAdd[item=ExistingItem[id=rope]]");
    }

    // Pins WEB-E2E-VARIANTS-2.
    @Test
    void aSingleBodyIsBoundToItsRecordWhateverThePlaceOfTheTag() throws Exception {
        HttpResponse<String> tagFirst = post("/changes", "{\"type\":\"set.name\",\"value\":\"Mira\"}");
        HttpResponse<String> tagLast = post("/changes", "{\"value\":\"Mira\",\"type\":\"set.name\"}");

        assertThat(tagFirst.statusCode()).isEqualTo(200);
        assertThat(MAPPER.readTree(tagFirst.body())).isEqualTo(MAPPER.readTree("{\"type\":\"set.name\",\"value\":\"Mira\"}"));
        assertThat(tagLast.body()).isEqualTo(tagFirst.body());
    }

    // Pins WEB-E2E-VARIANTS-3.
    @Test
    void theNestedItemUnionIsBoundToTheRecordOfItsOwnKind() throws Exception {
        List<String> bound = batch("[{\"type\":\"inventory.add\",\"item\":{\"kind\":\"existing\",\"id\":\"rope\"}},"
                + "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"new\",\"name\":\"Lantern\",\"locale\":\"en\"}}]");

        assertThat(bound).containsExactly("InventoryAdd[item=ExistingItem[id=rope]]",
                "InventoryAdd[item=NewItem[name=Lantern, locale=en]]");
    }

    // Pins WEB-E2E-VARIANTS-3.
    @Test
    void aMixedListIsBoundElementByElementInTheOrderOfTheList() throws Exception {
        List<String> bound = batch("[{\"type\":\"set.name\",\"value\":\"Mira\"},"
                + "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"new\",\"name\":\"Lantern\",\"locale\":\"en\"}},"
                + "{\"type\":\"set.strength\",\"value\":8},"
                + "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"existing\",\"id\":\"rope\"}},"
                + "{\"type\":\"set.name\",\"value\":\"Kai\"}]");

        assertThat(bound).containsExactly("SetName[value=Mira]",
                "InventoryAdd[item=NewItem[name=Lantern, locale=en]]", "SetStrength[value=8]",
                "InventoryAdd[item=ExistingItem[id=rope]]", "SetName[value=Kai]");
    }

    // Pins WEB-E2E-VARIANTS-4.
    @Test
    void theResponseCarriesTheTagFirstAndThenTheMembersOfTheRecord() throws Exception {
        HttpResponse<String> strength = post("/changes", "{\"value\":15,\"type\":\"set.strength\"}");
        HttpResponse<String> item = post("/changes",
                "{\"item\":{\"locale\":\"en\",\"name\":\"Lantern\",\"kind\":\"new\"},\"type\":\"inventory.add\"}");

        assertThat(strength.statusCode()).isEqualTo(200);
        assertThat(strength.body()).isEqualTo("{\"type\":\"set.strength\",\"value\":15}");
        assertThat(item.statusCode()).isEqualTo(200);
        assertThat(item.body()).isEqualTo(
                "{\"type\":\"inventory.add\",\"item\":{\"kind\":\"new\",\"name\":\"Lantern\",\"locale\":\"en\"}}");
    }

    // Pins WEB-E2E-VARIANTS-5.
    @Test
    void aTagNoVariantHasIsA422UnknownValueAtTypeListingTheThreeTags() throws Exception {
        HttpResponse<String> response = post("/changes", "{\"type\":\"dexterity\",\"value\":3}");

        assertInvalidBody(response);
        assertThat(renderedErrors(response.body())).containsExactly("UNKNOWN_VALUE|type|" + CHANGE_TAGS);
    }

    // Pins WEB-E2E-VARIANTS-6.
    @Test
    void aMissingTypeIsA422RequiredAtType() throws Exception {
        HttpResponse<String> response = post("/changes", "{\"value\":3}");

        assertInvalidBody(response);
        assertThat(renderedErrors(response.body())).containsExactly("REQUIRED|type|-");
    }

    // Pins WEB-E2E-VARIANTS-6.
    @Test
    void aMissingKindOfTheNestedItemIsA422RequiredAtItemKind() throws Exception {
        HttpResponse<String> response = post("/changes", "{\"type\":\"inventory.add\",\"item\":{\"id\":\"rope\"}}");

        assertInvalidBody(response);
        assertThat(renderedErrors(response.body())).containsExactly("REQUIRED|item.kind|-");
    }

    // Pins WEB-E2E-VARIANTS-7.
    @Test
    void aListWithOneBadElementNamesTheIndexOfThatElementInThePathAndOnlyThatElement() throws Exception {
        HttpResponse<String> unknown = post("/changes/batch", "[{\"type\":\"set.strength\",\"value\":1},"
                + "{\"type\":\"dexterity\"},{\"type\":\"set.name\",\"value\":\"Mira\"}]");
        HttpResponse<String> missing = post("/changes/batch", "[{\"type\":\"set.strength\",\"value\":1},"
                + "{\"type\":\"set.name\",\"value\":\"Mira\"},{\"value\":2}]");
        HttpResponse<String> nested = post("/changes/batch", "[{\"type\":\"set.strength\",\"value\":1},"
                + "{\"type\":\"inventory.add\",\"item\":{}}]");

        assertInvalidBody(unknown);
        assertThat(renderedErrors(unknown.body())).containsExactly("UNKNOWN_VALUE|1.type|" + CHANGE_TAGS);
        assertInvalidBody(missing);
        assertThat(renderedErrors(missing.body())).containsExactly("REQUIRED|2.type|-");
        assertInvalidBody(nested);
        assertThat(renderedErrors(nested.body())).containsExactly("REQUIRED|1.item.kind|-");
    }

    // Pins WEB-E2E-VARIANTS-8.
    @Test
    void theOpenApiDocumentDescribesBothUnionsWithOneOfADiscriminatorAndACompleteMapping() throws Exception {
        JsonNode schemas = openApi().path("components").path("schemas");

        JsonNode change = schemas.path(CHANGE);
        assertThat(refsOf(change.path("oneOf"))).containsExactly(ref("SetStrength"),
                ref("SetName"),
                ref("InventoryAdd"));
        assertThat(change.path("discriminator").path("propertyName").asText()).isEqualTo("type");
        JsonNode changeMapping = change.path("discriminator").path("mapping");
        assertThat(changeMapping.size()).isEqualTo(3);
        assertThat(changeMapping.path("set.strength").asText()).isEqualTo(ref("SetStrength"));
        assertThat(changeMapping.path("set.name").asText()).isEqualTo(ref("SetName"));
        assertThat(changeMapping.path("inventory.add").asText()).isEqualTo(ref("InventoryAdd"));
        JsonNode item = schemas.path(ITEM);
        assertThat(refsOf(item.path("oneOf"))).containsExactly(ref("ExistingItem"),
                ref("NewItem"));
        assertThat(item.path("discriminator").path("propertyName").asText()).isEqualTo("kind");
        JsonNode itemMapping = item.path("discriminator").path("mapping");
        assertThat(itemMapping.size()).isEqualTo(2);
        assertThat(itemMapping.path("existing").asText()).isEqualTo(ref("ExistingItem"));
        assertThat(itemMapping.path("new").asText()).isEqualTo(ref("NewItem"));
    }

    // Pins WEB-E2E-VARIANTS-8.
    @Test
    void bothRoutesListA422Response() throws Exception {
        JsonNode paths = openApi().path("paths");

        assertThat(paths.path("/changes").path("post").path("responses").has("422")).isTrue();
        assertThat(paths.path("/changes/batch").path("post").path("responses").has("422")).isTrue();
    }

    private static @NotNull String ref(@NotNull String simpleName) {
        return "#/components/schemas/org.kekrop.it.web.variants." + simpleName;
    }
}
