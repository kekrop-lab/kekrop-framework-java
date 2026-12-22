package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The main routing oracle: path/query/header/cookie group binding on real generated
 * dispatchers, a JSON body in and out, {@code Response<T>} headers and an outbound cookie with secure
 * defaults, an exception's own {@code @StatusCode} producing an RFC 7807 error body, a 422 for a query
 * parameter that will not parse, and — {@link ItemController} carrying both {@code @Get} and {@code
 * @Post} — the two-verbs-one-controller shape. Also the machine-readable {@code code}/{@code errors}
 * half of, end to end against a real generated dispatcher: a
 * ready-made exception's own fixed code ({@code NOT_FOUND}), the framework's own automatic {@code
 * MALFORMED_REQUEST} for a JSON-body-parse failure (a value-parse failure is a 422 since), a consumer-declared
 * exception's own {@code @ErrorCode} plus a single- and a MULTI-violation list ({@link
 * DuplicateItemNameException}, {@link PasswordRejectedException}), and the {@code 500} safety rule for a
 * genuinely unmapped exception that still carries violations ({@link
 * UnmappedViolationCarryingException}). Rework round 2 additionally proves items 2 (the status-derived
 * fallback, {@link BlockedItemNameException}) and 3 (two different {@code 409}s on one route,
 * distinguishable by {@code code}, {@link ReservedItemNameException} alongside {@link
 * DuplicateItemNameException}) — see WEB-E2E-SAMPLE-24.
 */
class ItemRoutingIT {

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

    /**
     * A raw JSON string body posted to {@code path} with {@code Content-Type: application/json} — the
     * shared shape every {@code create(...)}-family scenario below sends, {@code rawBody} possibly not
     * being valid JSON at all (the malformed-body scenario).
     */
    private @NotNull HttpResponse<String> postJson(@NotNull String path, @NotNull String rawBody) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(rawBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private @NotNull HttpResponse<String> postItemsBody(@NotNull String rawBody) throws Exception {
        return postJson("/items", rawBody);
    }

    // Pins WEB-E2E-SAMPLE-1.
    @Test
    void getByIdBindsThePathGroupAndWritesJson() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/items/7")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/json; charset=UTF-8");
        Item item = KekropJson.readValue(response.body(), Item.class);
        assertThat(item.id()).isEqualTo(7);
        assertThat(item.name()).isEqualTo("item-7");
    }

    // Pins WEB-E2E-SAMPLE-1.
    @Test
    void getByAnUnknownIdMapsTheExceptionsOwnStatusCodeToAnRfc7807Body() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/items/0")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        assertThat(response.body()).contains("\"status\":404");
        // KekropNotFoundException's own @ErrorCode("NOT_FOUND"), resolved by the real
        // generated dispatcher - never a guessed or status-derived value here.
        assertThat(ProblemBodies.code(response.body())).isEqualTo("NOT_FOUND");
        assertThat(ProblemBodies.hasErrors(response.body())).isFalse();
    }

    // Pins WEB-E2E-SAMPLE-2.
    @Test
    void listBindsTheQueryGroupWithItsBuildTimeParsedDefault() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/items")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        // limit defaults to 10 ( >= 2 ), so both fixture items are returned.
        assertThat(response.body()).contains("item-1").contains("item-2");
    }

    // Pins WEB-E2E-SAMPLE-2.
    @Test
    void aQueryParameterThatWillNotParseIsA422InvalidValue() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/items?limit=abc")).build(),
                HttpResponse.BodyHandlers.ofString());

        // : a query value that will not convert is a 422 INVALID_PARAMETER with an
        // INVALID_VALUE entry naming the field and its source — no longer the 400 MALFORMED_REQUEST
        // answered. The full contract table is ParameterValidationIT's.
        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        assertThat(response.body()).contains("\"status\":422");
        assertThat(ProblemBodies.code(response.body())).isEqualTo("INVALID_PARAMETER");
        assertThat(ProblemBodies.errors(response.body())).hasSize(1);
        assertThat(ProblemBodies.errors(response.body()).get(0).path("code").asText()).isEqualTo("INVALID_VALUE");
        assertThat(ProblemBodies.errors(response.body()).get(0).path("field").asText()).isEqualTo("limit");
        assertThat(ProblemBodies.errors(response.body()).get(0).path("in").asText()).isEqualTo("query");
    }

    // Pins WEB-E2E-SAMPLE-6.
    @Test
    void creatingAnItemWithADuplicateNameMapsToAConflictCarryingItsOwnCodeAndViolation() throws Exception {
        HttpResponse<String> response = postItemsBody("{\"name\":\"duplicate\"}");

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        // DuplicateItemNameException's own @ErrorCode, closer than KekropConflictException's inherited
        // CONFLICT would be, and its fixed violation list, carried unchanged from errors() into the
        // real response body.
        assertThat(ProblemBodies.code(response.body())).isEqualTo("DUPLICATE_ITEM_NAME");
        JsonNode errors = ProblemBodies.errors(response.body());
        assertThat(errors.size()).isEqualTo(1);
        assertThat(errors.get(0).get("code").asText()).isEqualTo("ALREADY_EXISTS");
        assertThat(errors.get(0).get("field").asText()).isEqualTo("name");
    }

    // Pins WEB-E2E-SAMPLE-25.
    @Test
    void aPasswordRejectionCarriesBothViolationsIssue472SOwnHeadlineExample() throws Exception {
        HttpResponse<String> response = postJson("/items/passwords", "{\"name\":\"whatever\"}");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        // PasswordRejectedException's own @ErrorCode("PASSWORD_REJECTED") and BOTH of its declared
        // violations, in order, unchanged from errors() (the
        // own illustrative example). A dedicated route, never combined with create()'s own throws clause -
        // this fixture's own point is a MULTI-violation list, a different scenario from the
        // 2+-throwables shape create() itself proves.
        assertThat(ProblemBodies.code(response.body())).isEqualTo("PASSWORD_REJECTED");
        JsonNode errors = ProblemBodies.errors(response.body());
        assertThat(errors.size()).isEqualTo(2);
        assertThat(errors.get(0).get("code").asText()).isEqualTo("TOO_SHORT");
        assertThat(errors.get(0).get("field").asText()).isEqualTo("password");
        assertThat(errors.get(1).get("code").asText()).isEqualTo("COMMON");
        assertThat(errors.get(1).get("field").asText()).isEqualTo("password");
    }

    // Pins WEB-E2E-SAMPLE-24.
    @Test
    void anExceptionWithNoErrorCodeAnywhereInItsHierarchyGetsTheStatusDerivedFallbackCode() throws Exception {
        HttpResponse<String> response = postJson("/items/blocked", "{\"name\":\"whatever\"}");

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        // BlockedItemNameException carries @StatusCode(403) and NO @ErrorCode anywhere in its hierarchy
        // - the fallback-search walk now
        // terminates cleanly at java.lang.Throwable instead of crashing real codegen, and
        // resolves to ProblemDetails's own status-derived code for 403.
        assertThat(ProblemBodies.code(response.body())).isEqualTo("FORBIDDEN");
        assertThat(ProblemBodies.hasErrors(response.body())).isFalse();
    }

    // Pins WEB-E2E-SAMPLE-24.
    @Test
    void twoDifferent409ExceptionsOnTheSameRouteAreDistinguishableByCode() throws Exception {
        HttpResponse<String> duplicate = postItemsBody("{\"name\":\"duplicate\"}");
        HttpResponse<String> reserved = postItemsBody("{\"name\":\"reserved\"}");

        // DuplicateItemNameException and ReservedItemNameException are declared TOGETHER in create()'s
        // own throws clause - the
        // 2+-declared-throwables catch-ordering walk now terminates cleanly at java.lang.Throwable
        // instead of crashing real codegen. Both map to 409, but carry their own, different
        // code - proving they are genuinely distinguishable on the same route.
        assertThat(duplicate.statusCode()).isEqualTo(409);
        assertThat(ProblemBodies.code(duplicate.body())).isEqualTo("DUPLICATE_ITEM_NAME");
        assertThat(reserved.statusCode()).isEqualTo(409);
        assertThat(ProblemBodies.code(reserved.body())).isEqualTo("RESERVED_ITEM_NAME");
    }

    // Pins WEB-E2E-SAMPLE-3.
    @Test
    void aMalformedJsonBodyIsA400WithMalformedRequestNeverBadRequest() throws Exception {
        HttpResponse<String> response = postItemsBody("{\"name\":");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        // KekropJsonParseException's own @ErrorCode("MALFORMED_REQUEST") - the one automatic
        // 400 left after moved every bound-value failure to 422 - never the generic
        // KekropBadRequestException catch's own BAD_REQUEST.
        assertThat(ProblemBodies.code(response.body())).isEqualTo("MALFORMED_REQUEST");
        assertThat(ProblemBodies.hasErrors(response.body())).isFalse();
    }

    // Pins WEB-HANDLER-BODYVALIDATION-1, WEB-HANDLER-BODYVALIDATION-4.
    @Test
    void aJsonBodyMissingARequiredMemberIsA422InvalidBodyNamingThePathAndNeverReachesTheRoute() throws Exception {
        HttpResponse<String> absent = postItemsBody("{}");
        HttpResponse<String> explicitNull = postItemsBody("{\"name\":null}");

        for (HttpResponse<String> response : List.of(absent, explicitNull)) {
            assertThat(response.statusCode()).isEqualTo(422);
            assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
            assertThat(ProblemBodies.code(response.body())).isEqualTo("INVALID_BODY");
            JsonNode errors = ProblemBodies.errors(response.body());
            assertThat(errors).hasSize(1);
            assertThat(errors.get(0).get("code").asText()).isEqualTo("REQUIRED");
            assertThat(errors.get(0).get("field").asText()).isEqualTo("name");
            assertThat(errors.get(0).has("in")).isFalse();
        }
    }

    // Pins WEB-E2E-SAMPLE-26.
    @Test
    void anUnmappedExceptionCarryingViolationsIsA500ThatLeaksNothing() throws Exception {
        HttpResponse<String> response = postItemsBody("{\"name\":\"boom\"}");

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json; charset=UTF-8");
        // UnmappedViolationCarryingException is declared nowhere in create(...)'s own throws clause, so
        // it falls through to kekrop-web-core's own generic 500 path - "the
        // existing safety rule stays".
        assertThat(ProblemBodies.code(response.body())).isEqualTo("INTERNAL_ERROR");
        assertThat(ProblemBodies.hasErrors(response.body())).isFalse();
        assertThat(response.body()).doesNotContain("internal secret").doesNotContain("SHOULD_NEVER_SURFACE");
    }

    // Pins WEB-E2E-SAMPLE-8.
    @Test
    void echoBindsPathQueryHeaderAndCookieInOneRequest() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/items/5/echo?filter=x&limit=3"))
                        .header("X-Echo", "echoed-header")
                        .header("Cookie", "session=echoed-cookie")
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        EchoResult result = KekropJson.readValue(response.body(), EchoResult.class);
        assertThat(result.id()).isEqualTo(5);
        assertThat(result.filter()).isEqualTo("x");
        assertThat(result.limit()).isEqualTo(3);
        assertThat(result.echoHeader()).isEqualTo("echoed-header");
        assertThat(result.sessionCookie()).isEqualTo("echoed-cookie");
    }

    // Pins WEB-E2E-SAMPLE-9.
    @Test
    void createTakesAJsonBodyAndReturnsAResponseWithHeaderAndSecureCookie() throws Exception {
        String requestBody = "{\"name\":\"widget\"}";

        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/items"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.headers().firstValue("X-Created-Id")).hasValue("42");
        String setCookie = response.headers().firstValue("Set-Cookie").orElseThrow();
        assertThat(setCookie).contains("session=created-42").contains("HttpOnly").contains("Secure")
                .contains("SameSite=Lax");
        Item created = KekropJson.readValue(response.body(), Item.class);
        assertThat(created.id()).isEqualTo(42);
        assertThat(created.name()).isEqualTo("widget");
    }
}
