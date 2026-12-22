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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.document.ApiDocumentAssembler;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The bound-value validation contract, end to end: every row of
 * the contract against a real generated dispatcher and a real started server — an unknown enum constant
 * and a non-numeric int in a query value ({@code 422 INVALID_PARAMETER}, {@code UNKNOWN_VALUE} with
 * {@code allowed} / {@code INVALID_VALUE}), a missing mandatory query value and header ({@code REQUIRED},
 * with {@code in}), EVERY violation of one request in ONE response — {@code PageQuery}'s range check
 * included — a path value that will not convert (the standard {@code 404}, no violation detail) and a
 * malformed JSON body (still {@code 400}, out of scope of the contract). {@link ValidationController}
 * is the route; {@link ValidationController#INVOCATIONS} proves a rejected request never reached it.
 */
class ParameterValidationIT {

    private static final @NotNull ObjectMapper MAPPER = new ObjectMapper();

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        KekropWebConfig config = KekropWebConfig.builder().port(0).build();
        web = KekropWeb.start(config);
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull URI uri(@NotNull String pathAndQuery) {
        return URI.create("http://localhost:" + web.port() + pathAndQuery);
    }

    /** {@code GET pathAndQuery}, with an {@code X-Tenant} header when {@code tenant} is non-null. */
    private @NotNull HttpResponse<String> get(@NotNull String pathAndQuery, @Nullable String tenant) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(pathAndQuery));
        if (tenant != null) {
            request.header("X-Tenant", tenant);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Every {@code errors[]} entry as {@code code|field|in|allowed}, {@code allowed} as {@code -} when absent. */
    private static @NotNull List<String> renderedErrors(@NotNull String body) throws Exception {
        List<String> rendered = new ArrayList<>();
        for (JsonNode error : ProblemBodies.errors(body)) {
            JsonNode allowed = error.path("allowed");
            rendered.add(error.path("code").asText() + "|" + error.path("field").asText() + "|"
                    + error.path("in").asText() + "|" + (allowed.isMissingNode() ? "-" : allowed.toString()));
        }
        return rendered;
    }

    private static void assertInvalidParameter(@NotNull HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        assertThat(ProblemBodies.code(response.body())).isEqualTo("INVALID_PARAMETER");
    }

    // Pins WEB-E2E-SAMPLE-4.
    @Test
    void aValidRequestReachesTheRouteMethodAndOptionalValuesKeepTheirDefaults() throws Exception {
        HttpResponse<String> response = get("/validation?term=cats", "acme");

        assertThat(response.statusCode()).isEqualTo(200);
        // status left out -> null ("-"), level -> its default 1, page/size -> PageQuery's own 0/25.
        assertThat(response.body()).isEqualTo("\"cats:-:1:0:25:acme\"");
        assertThat(get("/validation?term=cats&status=BLOCKED&level=3&page=2&size=10", "acme").body())
                .isEqualTo("\"cats:BLOCKED:3:2:10:acme\"");
    }

    // Pins WEB-E2E-SAMPLE-4.
    @Test
    void anUnknownEnumConstantIsA422UnknownValueListingTheAllowedConstants() throws Exception {
        int before = ValidationController.INVOCATIONS.get();

        HttpResponse<String> response = get("/validation?term=cats&status=abc", "acme");

        assertInvalidParameter(response);
        assertThat(renderedErrors(response.body()))
                .containsExactly("UNKNOWN_VALUE|status|query|[\"ACTIVE\",\"BLOCKED\",\"DELETED\"]");
        assertThat(ValidationController.INVOCATIONS.get()).as("the route method was never reached").isEqualTo(before);
    }

    // Pins WEB-E2E-SAMPLE-4.
    @Test
    void aNonNumericIntIsA422InvalidValueCarryingNoAllowedList() throws Exception {
        HttpResponse<String> response = get("/validation?term=cats&level=abc", "acme");

        assertInvalidParameter(response);
        assertThat(renderedErrors(response.body())).containsExactly("INVALID_VALUE|level|query|-");
    }

    // Pins WEB-E2E-SAMPLE-4.
    @Test
    void aMissingMandatoryQueryValueAndAMissingMandatoryHeaderAreRequiredViolations() throws Exception {
        HttpResponse<String> missingQuery = get("/validation", "acme");
        assertInvalidParameter(missingQuery);
        assertThat(renderedErrors(missingQuery.body())).containsExactly("REQUIRED|term|query|-");

        HttpResponse<String> missingHeader = get("/validation?term=cats", null);
        assertInvalidParameter(missingHeader);
        assertThat(renderedErrors(missingHeader.body())).containsExactly("REQUIRED|X-Tenant|header|-");
    }

    // Pins WEB-E2E-SAMPLE-4.
    @Test
    void aBadEnumAndABadPageSizeInOneRequestAreOneResponseListingBoth() throws Exception {
        int before = ValidationController.INVOCATIONS.get();

        HttpResponse<String> response = get("/validation?term=cats&status=abc&size=0", "acme");

        assertInvalidParameter(response);
        assertThat(renderedErrors(response.body())).containsExactlyInAnyOrder(
                "UNKNOWN_VALUE|status|query|[\"ACTIVE\",\"BLOCKED\",\"DELETED\"]",
                "OUT_OF_RANGE|size|query|-");
        assertThat(ValidationController.INVOCATIONS.get()).isEqualTo(before);
    }

    // Pins WEB-E2E-SAMPLE-4.
    @Test
    void everyViolationOfARequestIsReportedAtOnceAcrossQueryAndHeader() throws Exception {
        // No term, no X-Tenant, a bad enum, a bad int, a negative page and a page size over the maximum.
        HttpResponse<String> response = get("/validation?status=abc&level=x&page=-1&size=101", null);

        assertInvalidParameter(response);
        assertThat(renderedErrors(response.body())).containsExactlyInAnyOrder(
                "REQUIRED|term|query|-",
                "UNKNOWN_VALUE|status|query|[\"ACTIVE\",\"BLOCKED\",\"DELETED\"]",
                "INVALID_VALUE|level|query|-",
                "OUT_OF_RANGE|page|query|-",
                "OUT_OF_RANGE|size|query|-",
                "REQUIRED|X-Tenant|header|-");
    }

    // Pins WEB-E2E-SAMPLE-4.
    @Test
    void aPathValueThatWillNotConvertIsTheStandardNotFoundWithNoViolationDetail() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/items/abc")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        assertThat(ProblemBodies.code(response.body())).isEqualTo("NOT_FOUND");
        assertThat(ProblemBodies.hasErrors(response.body())).isFalse();
    }

    // Pins WEB-E2E-SAMPLE-4.
    @Test
    void aMalformedJsonBodyIsStillA400() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/items"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"name\":"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(ProblemBodies.code(response.body())).isEqualTo("MALFORMED_REQUEST");
    }

    @Test
    void theMergedOpenApiDocumentDeclaresThe422WhereAValueIsBoundAndNoLongerA400() throws Exception {
        JsonNode root = MAPPER.readTree(ApiDocumentAssembler.assembleOpenApi(getClass().getClassLoader(), KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE,
                KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION));

        JsonNode search = root.path("paths").path("/validation").path("get").path("responses");
        assertThat(search.has("400")).as("nothing in /validation can answer a 400 any more").isFalse();
        JsonNode invalidParameter = search.path("422").path("content").path("application/json").path("schema");
        assertThat(invalidParameter.path("properties").path("code").path("enum")).hasSize(1);
        assertThat(invalidParameter.path("properties").path("code").path("enum").get(0).asText())
                .isEqualTo("INVALID_PARAMETER");
        // The violation entry documents its own in (query/header/cookie) and allowed (an enum's constants).
        JsonNode violation = invalidParameter.path("properties").path("errors").path("items").path("properties");
        List<String> inValues = new ArrayList<>();
        violation.path("in").path("enum").forEach(value -> inValues.add(value.asText()));
        assertThat(inValues).containsExactly("query", "header", "cookie");
        assertThat(violation.path("allowed").path("type").asText()).isEqualTo("array");

        // A path-bound route documents the standard 404 for an unconvertible value, and no 400.
        JsonNode byId = root.path("paths").path("/items/{id}").path("get").path("responses");
        assertThat(byId.has("404")).isTrue();
        assertThat(byId.has("400")).isFalse();

        // A body-binding route keeps its 400 (malformed JSON), alongside the 415/413 it always had.
        JsonNode create = root.path("paths").path("/items").path("post").path("responses");
        assertThat(create.has("400")).isTrue();
    }
}
