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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.document.ApiDocumentAssembler;
import org.kekrop.web.core.problem.PageQueryValidator;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The paged-list-route oracle: {@link ItemController#page} proves {@code
 * PageQuery}'s own "extension" usage form ({@link ItemListQuery}), its generated {@code 422} validity
 * check, and the {@code web.page-size-max} setting — all against a real generated dispatcher and a real
 * started server, never a hand-built {@code ServiceLoader} fixture. See WEB-E2E-SAMPLE-15 and
 * WEB-E2E-SAMPLE-16 for the scenario list this class implements, and this class's own
 * {@link #theMergedOpenApiDocumentDescribesTheInheritedPageQueryParametersTheInvalidParameterCodeAndTheItemResponsePageSchema}
 * for the {@code KekropPage<ItemResponse>} -&gt; {@code ItemResponsePage} OpenAPI schema naming
 * rule, proven here once / fixed the {@code kekrop-web-handler} record-DTO defect that
 * used to block it.
 */
class ItemPagingIT {

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(defaultConfig());
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private static @NotNull KekropWebConfig defaultConfig() {
        return KekropWebConfig.builder().port(0).build();
    }

    private @NotNull HttpResponse<String> get(int port, @NotNull String pathAndQuery) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private @NotNull HttpResponse<String> get(@NotNull String pathAndQuery) throws Exception {
        return get(web.port(), pathAndQuery);
    }

    // Pins WEB-E2E-SAMPLE-15.
    /**
     * Scenario 1: the route answers {@code {"items":[...],"countTotal":N}},
     * and a page past the end answers {@code "items":[]}, never an absent key.
     */
    @Test
    void pagedRouteAnswersItemsAndCountTotalIncludingAnEmptyPastTheEndPage() throws Exception {
        HttpResponse<String> firstPage = get("/items/paged");

        assertThat(firstPage.statusCode()).isEqualTo(200);
        JsonNode firstPageBody = new ObjectMapper().readTree(firstPage.body());
        assertThat(firstPageBody.get("items")).hasSize(3);
        assertThat(itemNames(firstPageBody)).containsExactly("item-1", "item-2", "item-3");
        assertThat(firstPageBody.get("countTotal").asLong()).isEqualTo(3L);

        // page=1 with the default size=25 lies past the end of the 3-row fixture: an empty array, never
        // an absent "items" key, and countTotal unchanged.
        HttpResponse<String> pastTheEnd = get("/items/paged?page=1");
        assertThat(pastTheEnd.statusCode()).isEqualTo(200);
        JsonNode pastTheEndBody = new ObjectMapper().readTree(pastTheEnd.body());
        assertThat(pastTheEndBody.has("items")).isTrue();
        assertThat(pastTheEndBody.get("items")).isEmpty();
        assertThat(pastTheEndBody.get("countTotal").asLong()).isEqualTo(3L);
    }

    // Pins WEB-E2E-SAMPLE-15.
    /**
     * Scenario 2: omitted {@code page}/{@code size} default to {@code 0}/
     * {@code 25}, and the route method actually receives them — proven by an omitted request answering
     * byte-for-byte the same body as one naming {@code page=0&size=25} explicitly.
     */
    @Test
    void omittedPageAndSizeDefaultToZeroAndTwentyFiveAndReachTheRouteMethod() throws Exception {
        HttpResponse<String> omitted = get("/items/paged");
        HttpResponse<String> explicit = get("/items/paged?page=0&size=25");

        assertThat(omitted.statusCode()).isEqualTo(200);
        assertThat(explicit.statusCode()).isEqualTo(200);
        assertThat(omitted.body()).isEqualTo(explicit.body());
    }

    // Pins WEB-E2E-SAMPLE-15.
    /**
     * Scenario 3: {@code page=-1}, {@code size=0} and {@code size=101} each
     * answer {@code 422} {@code INVALID_PARAMETER} with the matching {@code OUT_OF_RANGE} entries (both the
     * violated {@code field} name AND its own {@code code} — {@link PageQueryValidator
     * #VIOLATION_CODE_OUT_OF_RANGE}: the field name alone left this scenario unable
     * to distinguish {@code OUT_OF_RANGE} from a hypothetical future different code on the same field);
     * both violations at once are reported together; the route method is never called on this path.
     */
    @Test
    void outOfRangePageOrSizeIsA422WithMatchingViolationsAndNeverReachesTheRouteMethod() throws Exception {
        int invocationsBefore = ItemController.PAGE_ROUTE_INVOCATIONS.get();

        HttpResponse<String> negativePage = get("/items/paged?page=-1");
        assertThat(negativePage.statusCode()).isEqualTo(422);
        assertThat(ProblemBodies.code(negativePage.body())).isEqualTo("INVALID_PARAMETER");
        assertThat(violationFieldCodePairs(negativePage.body())).containsExactly(
                fieldCodePair("page", PageQueryValidator.VIOLATION_CODE_OUT_OF_RANGE));
        // every entry names the request source it was read from.
        assertThat(ProblemBodies.errors(negativePage.body()).get(0).path("in").asText()).isEqualTo("query");

        HttpResponse<String> zeroSize = get("/items/paged?size=0");
        assertThat(zeroSize.statusCode()).isEqualTo(422);
        assertThat(ProblemBodies.code(zeroSize.body())).isEqualTo("INVALID_PARAMETER");
        assertThat(violationFieldCodePairs(zeroSize.body())).containsExactly(
                fieldCodePair("size", PageQueryValidator.VIOLATION_CODE_OUT_OF_RANGE));

        // The default web.page-size-max is 100 (KekropWebConfig.DEFAULT_PAGE_SIZE_MAX): 101 is one past it.
        HttpResponse<String> tooLargeSize = get("/items/paged?size=101");
        assertThat(tooLargeSize.statusCode()).isEqualTo(422);
        assertThat(ProblemBodies.code(tooLargeSize.body())).isEqualTo("INVALID_PARAMETER");
        assertThat(violationFieldCodePairs(tooLargeSize.body())).containsExactly(
                fieldCodePair("size", PageQueryValidator.VIOLATION_CODE_OUT_OF_RANGE));

        // Both violations at once, reported together rather than stopping at the first.
        HttpResponse<String> both = get("/items/paged?page=-1&size=0");
        assertThat(both.statusCode()).isEqualTo(422);
        assertThat(ProblemBodies.code(both.body())).isEqualTo("INVALID_PARAMETER");
        assertThat(violationFieldCodePairs(both.body())).containsExactlyInAnyOrder(
                fieldCodePair("page", PageQueryValidator.VIOLATION_CODE_OUT_OF_RANGE),
                fieldCodePair("size", PageQueryValidator.VIOLATION_CODE_OUT_OF_RANGE));

        // None of the four rejected requests above ever reached ItemController#page itself.
        assertThat(ItemController.PAGE_ROUTE_INVOCATIONS.get()).isEqualTo(invocationsBefore);
    }

    // Pins WEB-E2E-SAMPLE-15.
    /**
     * Scenario 4: a server started with a raised {@code web.page-size-max}
     * (here {@code 500}) accepts {@code size=500} — refused by the server started with the default
     * {@code 100} above.
     */
    @Test
    void aRaisedPageSizeMaxAcceptsALargerSize() throws Exception {
        KekropWebConfig raisedConfig = KekropWebConfig.builder().port(0).pageSizeMax(500).build();
        KekropWeb raisedWeb = KekropWeb.start(raisedConfig);
        try {
            // size=101 is still refused by this suite's own default-config server (scenario 3), so the
            // acceptance below is genuinely due to the raised setting, not to size=500 being harmless.
            HttpResponse<String> response = get(raisedWeb.port(), "/items/paged?size=500");
            assertThat(response.statusCode()).isEqualTo(200);
        } finally {
            raisedWeb.close();
        }
    }

    // Pins WEB-E2E-SAMPLE-16.
    /**
     * Scenario 5: the served {@code /kekrop/openapi.json} names the
     * {@code /items/paged} operation with the inherited {@code page}/{@code size} query parameters, a
     * {@code 422} response with {@code code} enum {@code INVALID_PARAMETER}, and the {@code ItemResponsePage}
     * schema for the route's {@code KekropPage<ItemResponse>} return type — {@code items} an array of
     * {@code $ref ItemResponse} (the naming rule).
     *
     * <p>The {@code ItemResponsePage}/{@code $ref ItemResponse} half was blocked by a confirmed
     * {@code kekrop-web-handler} defect found while implementing this Task (record DTOs resolved to an
     * honest empty {@code {}} schema instead of a real {@code $ref}, since {@code OpenApiFragmentGenerator}
     * only recognized a {@code KekropPlainClass}/{@code KekropEnum} neighbor, never the distinct {@code
     * KekropRecord} node); it is asserted here now that fixed the resolution and hardened the
     * underlying ASM record reading it depends on. See WEB-E2E-SAMPLE-16.
     */
    @Test
    void theMergedOpenApiDocumentDescribesTheInheritedPageQueryParametersTheInvalidParameterCodeAndTheItemResponsePageSchema()
            throws Exception {
        byte[] merged = ApiDocumentAssembler.assembleOpenApi(getClass().getClassLoader(), KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE,
                KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);
        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(merged);

        JsonNode getOperation = root.path("paths").path("/items/paged").path("get");
        assertThat(getOperation.isMissingNode()).isFalse();

        // ItemListQuery extends PageQuery: the inherited page/size query parameters are documented on
        // this route exactly as if declared directly on ItemListQuery itself.
        List<String> queryParamNames = new ArrayList<>();
        for (JsonNode parameter : getOperation.path("parameters")) {
            queryParamNames.add(parameter.path("name").asText());
        }
        assertThat(queryParamNames).contains("page", "size");

        // The 422 response's own code enum names exactly INVALID_PARAMETER (the one code of the bound-value
        // contract) - the same mechanically-derived-enum shape OpenApiFragmentsIT already proves for
        // other routes' error codes.
        JsonNode invalidQuerySchema =
                getOperation.path("responses").path("422").path("content").path("application/json").path("schema");
        List<String> codeEnum = new ArrayList<>();
        for (JsonNode value : invalidQuerySchema.path("properties").path("code").path("enum")) {
            codeEnum.add(value.asText());
        }
        assertThat(codeEnum).containsExactly("INVALID_PARAMETER");

        // The 200 response's own schema is a $ref to the named ItemResponsePage schema (the
        // KekropPage<T> -> TPage naming rule: KekropPage<ItemResponse> -> ItemResponsePage).
        JsonNode successSchema =
                getOperation.path("responses").path("200").path("content").path("application/json").path("schema");
        assertThat(successSchema.path("$ref").asText()).isEqualTo("#/components/schemas/ItemResponsePage");

        // ItemResponsePage itself: an object whose "items" is an array of $ref ItemResponse, never the
        // honest-empty {} schema the pre- / record-DTO defect used to produce.
        JsonNode itemResponsePageSchema = root.path("components").path("schemas").path("ItemResponsePage");
        assertThat(itemResponsePageSchema.path("type").asText()).isEqualTo("object");
        JsonNode itemsProperty = itemResponsePageSchema.path("properties").path("items");
        assertThat(itemsProperty.path("type").asText()).isEqualTo("array");
        assertThat(itemsProperty.path("items").path("$ref").asText())
                .isEqualTo("#/components/schemas/" + ItemResponse.class.getName());

        // ItemResponse's own object schema is a real DTO shape (id/name), not the honest-empty {} the
        // defect used to produce for a record.
        JsonNode itemResponseSchema = root.path("components").path("schemas").path(ItemResponse.class.getName());
        assertThat(itemResponseSchema.path("type").asText()).isEqualTo("object");
        assertThat(itemResponseSchema.path("properties").fieldNames())
                .toIterable().containsExactlyInAnyOrder("id", "name");
    }

    private static @NotNull List<String> itemNames(@NotNull JsonNode pageBody) {
        List<String> names = new ArrayList<>();
        for (JsonNode item : pageBody.get("items")) {
            names.add(item.get("name").asText());
        }
        return names;
    }

    /**
     * Every {@code errors[]} entry of {@code body} as a {@code field:code} pair:
     * The scenario requires the matching {@code OUT_OF_RANGE} code alongside the violated field's own name,
     * not the field name alone — collecting both together in one string lets the scenario assert them as
     * one atomic fact per entry, rather than the field name and the code being checked (or, before this, NOT checked) independently.
     */
    private static @NotNull List<String> violationFieldCodePairs(@NotNull String body) throws Exception {
        List<String> pairs = new ArrayList<>();
        for (JsonNode violation : ProblemBodies.errors(body)) {
            pairs.add(fieldCodePair(violation.path("field").asText(), violation.path("code").asText()));
        }
        return pairs;
    }

    private static @NotNull String fieldCodePair(@NotNull String field, @NotNull String code) {
        return field + ":" + code;
    }
}
