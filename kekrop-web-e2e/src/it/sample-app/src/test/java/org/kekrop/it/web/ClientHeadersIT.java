package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real-HTTP oracle for comma-separated header binding through a REAL
 * {@code kekrop-maven-plugin}-generated dispatcher ({@link ClientHeadersController}): the whole value
 * reaches a {@code String} member, the same header split into items reaches a {@code List<String>}
 * member, an absent header gives {@code null} and an empty list, and the served OpenAPI document shows
 * the list member as an array header parameter.
 */
class ClientHeadersIT {

    private static final @NotNull String ACCEPT_LANGUAGE = "de, ru;q=0.9, en;q=0.8";
    private static final @NotNull String USER_AGENT = "Mozilla/5.0 (KHTML, like Gecko)";

    private @Nullable KekropWeb web;
    private final @NotNull HttpClient httpClient = HttpClient.newHttpClient();

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    // Pins WEB-E2E-SAMPLE-30.
    /** A comma-separated Accept-Language and a User-Agent containing a comma. */
    @Test
    void aCommaSeparatedHeaderReachesTheStringWhole() throws Exception {
        web = KekropWeb.start(config(false));

        ClientHeadersResult result = get(HttpRequest.newBuilder(uri("/client-headers"))
                .header("Accept-Language", ACCEPT_LANGUAGE)
                .header("User-Agent", USER_AGENT));

        assertThat(result.acceptLanguage()).isEqualTo(ACCEPT_LANGUAGE);
        assertThat(result.acceptLanguageItems()).containsExactly("de", "ru;q=0.9", "en;q=0.8");
        assertThat(result.userAgent()).isEqualTo(USER_AGENT);
    }

    // Pins WEB-E2E-SAMPLE-31.
    /** The header on two lines. */
    @Test
    void aRepeatedHeaderJoinsItsLinesInTheStringAndListsThemInTheList() throws Exception {
        web = KekropWeb.start(config(false));

        ClientHeadersResult result = get(HttpRequest.newBuilder(uri("/client-headers"))
                .header("Accept-Language", "de")
                .header("Accept-Language", "ru;q=0.9")
                .header("User-Agent", USER_AGENT));

        assertThat(result.acceptLanguage()).isEqualTo("de, ru;q=0.9");
        assertThat(result.acceptLanguageItems()).containsExactly("de", "ru;q=0.9");
    }

    // Pins WEB-E2E-SAMPLE-31.
    /** No Accept-Language at all: null and an empty list, never a 422. */
    @Test
    void anAbsentHeaderGivesNullAndAnEmptyList() throws Exception {
        web = KekropWeb.start(config(false));

        ClientHeadersResult result = get(HttpRequest.newBuilder(uri("/client-headers"))
                .header("User-Agent", USER_AGENT));

        assertThat(result.acceptLanguage()).isNull();
        assertThat(result.acceptLanguageItems()).isEmpty();
    }

    // Pins WEB-E2E-SAMPLE-32.
    /** The served OpenAPI document describes the list member as an array header parameter. */
    @Test
    void theServedOpenApiDocumentShowsTheListMemberAsAnArrayHeaderParameter() throws Exception {
        web = KekropWeb.start(config(true));

        HttpResponse<String> response = httpClient.send(
                HttpRequest.newBuilder(uri(KekropWeb.OPENAPI_DOCUMENT_PATH)).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode parameters = new ObjectMapper().readTree(response.body())
                .path("paths").path("/client-headers").path("get").path("parameters");
        boolean arrayHeaderFound = false;
        for (JsonNode parameter : parameters) {
            if ("header".equals(parameter.path("in").asText())
                    && "Accept-Language".equalsIgnoreCase(parameter.path("name").asText())
                    && "array".equals(parameter.path("schema").path("type").asText())) {
                arrayHeaderFound = true;
            }
        }
        assertThat(arrayHeaderFound)
                .as("an Accept-Language header parameter with an array schema in %s", parameters)
                .isTrue();
    }

    private @NotNull ClientHeadersResult get(@NotNull HttpRequest.Builder request) throws Exception {
        HttpResponse<String> response = httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return KekropJson.readValue(response.body(), ClientHeadersResult.class);
    }

    private @NotNull URI uri(@NotNull String path) {
        KekropWeb started = web;
        assertThat(started).as("web must be started first").isNotNull();
        return URI.create("http://localhost:" + started.port() + path);
    }

    private static @NotNull KekropWebConfig config(boolean serveApiDocument) {
        return KekropWebConfig.builder().port(0).apiDocumentServedOverHttp(serveApiDocument).build();
    }
}
