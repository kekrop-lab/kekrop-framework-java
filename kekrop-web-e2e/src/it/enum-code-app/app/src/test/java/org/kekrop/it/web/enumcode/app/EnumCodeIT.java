package org.kekrop.it.web.enumcode.app;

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
 * The enum wire code end to end, in the shape of a consumer: the enums come from a separate domain module that
 * depends only on {@code kekrop-enum-code}, the controller is woven by the real plugin and handler, and every
 * assertion goes over HTTP against the started server or against the OpenAPI document it assembles.
 */
class EnumCodeIT {

    private static final @NotNull ObjectMapper MAPPER = new ObjectMapper();
    private static final @NotNull String CODES = "[\"sleightOfHand\",\"skill.athletics\",\"STEALTH\"]";
    private static final @NotNull String LEVEL_NAMES = "[\"LOW\",\"MID\",\"HIGH\"]";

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

    private @NotNull HttpResponse<String> get(@NotNull String pathAndQuery) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + pathAndQuery)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private @NotNull HttpResponse<String> post(@NotNull String path, @NotNull String json) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Every {@code errors[]} entry as {@code code|field|in|allowed}, {@code allowed} as {@code -} when absent. */
    private static @NotNull List<String> renderedErrors(@NotNull String body) throws Exception {
        List<String> rendered = new ArrayList<>();
        for (JsonNode error : MAPPER.readTree(body).path("errors")) {
            JsonNode allowed = error.path("allowed");
            rendered.add(error.path("code").asText() + "|" + error.path("field").asText() + "|"
                    + error.path("in").asText() + "|" + (allowed.isMissingNode() ? "-" : allowed.toString()));
        }
        return rendered;
    }

    /** The OpenAPI document as the running server serves it. */
    private @NotNull JsonNode openApi() throws Exception {
        HttpResponse<String> response = get(KekropWeb.OPENAPI_DOCUMENT_PATH);
        assertThat(response.statusCode()).isEqualTo(200);
        return MAPPER.readTree(response.body());
    }

    private static @NotNull String enumOf(@NotNull JsonNode schema) {
        return schema.path("enum").toString();
    }

    private static @NotNull JsonNode parameterSchema(@NotNull JsonNode operation, @NotNull String name) {
        for (JsonNode parameter : operation.path("parameters")) {
            if (name.equals(parameter.path("name").asText())) {
                return parameter.path("schema");
            }
        }
        throw new AssertionError("no parameter " + name + " in " + operation);
    }

    // Pins WEB-E2E-ENUMCODE-1, WEB-E2E-ENUMCODE-2.
    @Test
    void aBodyRoundTripsTheConstantsByCodeAndTheUncodedEnumByName() throws Exception {
        String request = "{\"skill\":\"sleightOfHand\",\"level\":\"MID\",\"extras\":[\"skill.athletics\",\"STEALTH\"]}";

        HttpResponse<String> response = post("/skills/card", request);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(MAPPER.readTree(response.body())).isEqualTo(MAPPER.readTree(request));
    }

    // Pins WEB-E2E-ENUMCODE-2.
    @Test
    void theJavaNameOfACodedConstantInABodyFieldIsA422UnknownValueListingTheCodes() throws Exception {
        HttpResponse<String> response = post("/skills/card",
                "{\"skill\":\"SLEIGHT_OF_HAND\",\"level\":\"MID\",\"extras\":[]}");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(MAPPER.readTree(response.body()).path("code").asText()).isEqualTo("INVALID_BODY");
        assertThat(renderedErrors(response.body())).containsExactly("UNKNOWN_VALUE|skill||" + CODES);
    }

    // Pins WEB-E2E-ENUMCODE-2.
    @Test
    void theJavaNameOfACodedConstantInAListElementOfABodyIsA422UnknownValueAtTheElementPath() throws Exception {
        HttpResponse<String> response = post("/skills/card",
                "{\"skill\":\"STEALTH\",\"level\":\"MID\",\"extras\":[\"ATHLETICS\"]}");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(MAPPER.readTree(response.body()).path("code").asText()).isEqualTo("INVALID_BODY");
        assertThat(renderedErrors(response.body())).containsExactly("UNKNOWN_VALUE|extras.0||" + CODES);
    }

    // Pins WEB-E2E-ENUMCODE-2.
    @Test
    void anUnknownCodeInABodyFieldIsA422UnknownValueListingTheCodes() throws Exception {
        HttpResponse<String> response = post("/skills/card",
                "{\"skill\":\"juggling\",\"level\":\"MID\",\"extras\":[]}");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(MAPPER.readTree(response.body()).path("code").asText()).isEqualTo("INVALID_BODY");
        assertThat(renderedErrors(response.body())).containsExactly("UNKNOWN_VALUE|skill||" + CODES);
    }

    // Pins WEB-E2E-ENUMCODE-2.
    @Test
    void anUnknownNameOfTheUncodedEnumAndAnUnknownListElementAreReportedTogetherInOrder() throws Exception {
        HttpResponse<String> response = post("/skills/card",
                "{\"skill\":\"STEALTH\",\"level\":\"mid\",\"extras\":[\"sleightOfHand\",\"juggling\"]}");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(renderedErrors(response.body())).containsExactly(
                "UNKNOWN_VALUE|level||" + LEVEL_NAMES, "UNKNOWN_VALUE|extras.1||" + CODES);
    }

    // Pins WEB-E2E-ENUMCODE-5.
    @Test
    void aJsonNumberInABodyFieldOrListElementIsA422UnknownValueNeverAnOrdinal() throws Exception {
        HttpResponse<String> field = post("/skills/card", "{\"skill\":1,\"level\":\"MID\",\"extras\":[]}");
        HttpResponse<String> element = post("/skills/card",
                "{\"skill\":\"STEALTH\",\"level\":\"MID\",\"extras\":[\"sleightOfHand\",2]}");

        assertThat(field.statusCode()).isEqualTo(422);
        assertThat(renderedErrors(field.body())).containsExactly("UNKNOWN_VALUE|skill||" + CODES);
        assertThat(element.statusCode()).isEqualTo(422);
        assertThat(renderedErrors(element.body())).containsExactly("UNKNOWN_VALUE|extras.1||" + CODES);
    }

    private static final @NotNull List<String> NON_STRING_VALUES = List.of("0", "1", "true", "{}", "[]", "1.5");

    // Pins WEB-E2E-ENUMCODE-5.
    @Test
    void aNonStringValueInACodedBodyFieldIsA422UnknownValueListingTheCodes() throws Exception {
        for (String value : NON_STRING_VALUES) {
            HttpResponse<String> response = post("/skills/card",
                    "{\"skill\":" + value + ",\"level\":\"MID\",\"extras\":[]}");

            assertThat(response.statusCode()).as("skill = %s", value).isEqualTo(422);
            assertThat(MAPPER.readTree(response.body()).path("code").asText()).isEqualTo("INVALID_BODY");
            assertThat(renderedErrors(response.body())).as("skill = %s", value)
                    .containsExactly("UNKNOWN_VALUE|skill||" + CODES);
        }
    }

    // Pins WEB-E2E-ENUMCODE-5.
    @Test
    void aNonStringValueInAnUncodedBodyFieldIsA422UnknownValueListingTheNames() throws Exception {
        for (String value : NON_STRING_VALUES) {
            HttpResponse<String> response = post("/skills/card",
                    "{\"skill\":\"STEALTH\",\"level\":" + value + ",\"extras\":[]}");

            assertThat(response.statusCode()).as("level = %s", value).isEqualTo(422);
            assertThat(MAPPER.readTree(response.body()).path("code").asText()).isEqualTo("INVALID_BODY");
            assertThat(renderedErrors(response.body())).as("level = %s", value)
                    .containsExactly("UNKNOWN_VALUE|level||" + LEVEL_NAMES);
        }
    }

    // Pins WEB-E2E-ENUMCODE-2.
    @Test
    void aBodyThatIsNotValidJsonStillAnswers400() throws Exception {
        HttpResponse<String> response = post("/skills/card", "{\"skill\":\"juggling\"");

        assertThat(response.statusCode()).isEqualTo(400);
    }

    // Pins WEB-E2E-ENUMCODE-2.
    @Test
    void aPathValueGivenByCodeBindsToTheConstant() throws Exception {
        HttpResponse<String> response = get("/skills/skill.athletics/HIGH");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("\"ATHLETICS:HIGH\"");
    }

    // Pins WEB-E2E-ENUMCODE-2.
    @Test
    void theJavaNameOfACodedConstantInAPathIsTheStandardNotFound() throws Exception {
        HttpResponse<String> response = get("/skills/SLEIGHT_OF_HAND/HIGH");

        assertThat(response.statusCode()).isEqualTo(404);
    }

    // Pins WEB-E2E-ENUMCODE-2.
    @Test
    void queryValuesGivenByCodeBindAndTheListFormBindsEveryElement() throws Exception {
        HttpResponse<String> response = get(
                "/skills?skill=sleightOfHand&skills=skill.athletics&skills=STEALTH&level=LOW");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("\"SLEIGHT_OF_HAND:[ATHLETICS, STEALTH]:LOW:ATHLETICS\"");
    }

    // Pins WEB-E2E-ENUMCODE-2.
    @Test
    void aQueryDefaultGivenByCodeBindsToItsConstantAndAnExplicitValueOverridesIt() throws Exception {
        assertThat(get("/skills").body()).isEqualTo("\"-:[]:-:ATHLETICS\"");
        assertThat(get("/skills?preferred=sleightOfHand").body()).isEqualTo("\"-:[]:-:SLEIGHT_OF_HAND\"");
    }

    // Pins WEB-E2E-ENUMCODE-2.
    @Test
    void theJavaNameOfACodedConstantAsAQueryValueIsA422UnknownValueListingTheCodes() throws Exception {
        HttpResponse<String> response = get("/skills?skill=SLEIGHT_OF_HAND");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(MAPPER.readTree(response.body()).path("code").asText()).isEqualTo("INVALID_PARAMETER");
        assertThat(renderedErrors(response.body())).containsExactly("UNKNOWN_VALUE|skill|query|" + CODES);
    }

    // Pins WEB-E2E-ENUMCODE-2.
    @Test
    void theJavaNameOfACodedConstantInAListQueryIsA422UnknownValueListingTheCodes() throws Exception {
        HttpResponse<String> response = get("/skills?skills=STEALTH&skills=ATHLETICS");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(renderedErrors(response.body())).containsExactly("UNKNOWN_VALUE|skills|query|" + CODES);
    }

    // Pins WEB-E2E-ENUMCODE-3.
    @Test
    void theUncodedEnumBindsByNameAndRefusesAnUnknownNameListingTheNames() throws Exception {
        assertThat(get("/skills/STEALTH/MID").body()).isEqualTo("\"STEALTH:MID\"");

        HttpResponse<String> response = get("/skills?level=mid");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(renderedErrors(response.body())).containsExactly("UNKNOWN_VALUE|level|query|" + LEVEL_NAMES);
    }

    // Pins WEB-E2E-ENUMCODE-4.
    @Test
    void theOpenApiDocumentListsExactlyTheCodesOfTheCodedEnumAndTheNamesOfTheOther() throws Exception {
        JsonNode root = openApi();

        JsonNode card = root.path("components").path("schemas")
                .path("org.kekrop.it.web.enumcode.app.SkillCard").path("properties");
        assertThat(enumOf(card.path("skill"))).isEqualTo(CODES);
        assertThat(enumOf(card.path("level"))).isEqualTo(LEVEL_NAMES);
        assertThat(enumOf(card.path("extras").path("items"))).isEqualTo(CODES);
        JsonNode search = root.path("paths").path("/skills").path("get");
        assertThat(enumOf(parameterSchema(search, "skill"))).isEqualTo(CODES);
        assertThat(enumOf(parameterSchema(search, "skills").path("items"))).isEqualTo(CODES);
        assertThat(enumOf(parameterSchema(search, "level"))).isEqualTo(LEVEL_NAMES);
        JsonNode byPath = root.path("paths").path("/skills/{skill}/{level}").path("get");
        assertThat(enumOf(parameterSchema(byPath, "skill"))).isEqualTo(CODES);
        assertThat(enumOf(parameterSchema(byPath, "level"))).isEqualTo(LEVEL_NAMES);
    }
}
