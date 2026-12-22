package org.kekrop.it.conditionalget;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The standing oracle of {@code @ConditionalGet}: the woven catalog routes answer {@code 304} to a matching
 * {@code If-None-Match} over real HTTP against a started {@link KekropWeb}, and the served OpenAPI document
 * lists the {@code 304} for both.
 */
class ConditionalGetIT {

    private static final @NotNull String OTHER_TAG = "\"some-other-version\"";

    private KekropWeb web;
    private HttpClient client;

    @BeforeEach
    void startApplication() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).apiDocumentServedOverHttp(true).build());
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopApplication() {
        client.close();
        web.close();
    }

    private @NotNull HttpResponse<String> send(@NotNull String verb, @Nullable String ifNoneMatch) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + "/catalog"))
                .method(verb, HttpRequest.BodyPublishers.noBody());
        if (ifNoneMatch != null) {
            request.header("If-None-Match", ifNoneMatch);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** The tag the route currently serves, read off an unconditional request. */
    private @NotNull String currentTag(@NotNull String verb) throws Exception {
        String tag = send(verb, null).headers().firstValue("ETag").orElse(null);
        assertThat(tag).isNotNull();
        return tag;
    }

    private static void assertNotModified(@NotNull HttpResponse<String> response, @NotNull String tag) {
        assertThat(response.statusCode()).isEqualTo(304);
        assertThat(response.body()).isEmpty();
        assertThat(response.headers().firstValue("ETag")).hasValue(tag);
        assertThat(response.headers().firstValue("Content-Type")).isEmpty();
    }

    // Pins WEB-E2E-CONDITIONALGET-2.
    @Test
    @DisplayName("GET without If-None-Match answers 200 with the body and an ETag")
    void getWithoutIfNoneMatchAnswers200WithBodyAndETag() throws Exception {
        HttpResponse<String> response = send("GET", null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("ETag")).isPresent();
        JsonNode body = new ObjectMapper().readTree(response.body());
        assertThat(body.path("title").asText()).isEqualTo("Spring list");
        assertThat(body.path("books").asInt()).isEqualTo(12);
    }

    // Pins WEB-E2E-CONDITIONALGET-2.
    @Test
    @DisplayName("GET sending the current tag back answers 304 with an empty body, the ETag and no Content-Type")
    void getWithTheCurrentTagAnswers304WithEmptyBody() throws Exception {
        String tag = currentTag("GET");

        HttpResponse<String> response = send("GET", tag);

        assertNotModified(response, tag);
    }

    // Pins WEB-E2E-CONDITIONALGET-3.
    @Test
    @DisplayName("GET with a different tag answers 200 with the body")
    void getWithADifferentTagAnswers200() throws Exception {
        String tag = currentTag("GET");

        HttpResponse<String> response = send("GET", OTHER_TAG);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("ETag")).hasValue(tag);
        assertThat(response.body()).contains("Spring list");
    }

    // Pins WEB-E2E-CONDITIONALGET-3.
    @Test
    @DisplayName("GET with * answers 304")
    void getWithStarAnswers304() throws Exception {
        String tag = currentTag("GET");

        HttpResponse<String> response = send("GET", "*");

        assertNotModified(response, tag);
    }

    // Pins WEB-E2E-CONDITIONALGET-3.
    @Test
    @DisplayName("GET with the weak form of the current tag answers 304 (weak comparison)")
    void getWithTheWeakFormAnswers304() throws Exception {
        String tag = currentTag("GET");

        HttpResponse<String> response = send("GET", "W/" + tag);

        assertNotModified(response, tag);
    }

    // Pins WEB-E2E-CONDITIONALGET-3.
    @Test
    @DisplayName("GET with a list holding the current tag in the middle answers 304")
    void getWithAListHoldingTheTagInTheMiddleAnswers304() throws Exception {
        String tag = currentTag("GET");

        HttpResponse<String> response = send("GET", OTHER_TAG + ", " + tag + ", \"yet-another\"");

        assertNotModified(response, tag);
    }

    // Pins WEB-E2E-CONDITIONALGET-4.
    @Test
    @DisplayName("HEAD without If-None-Match and with a different tag answers 200 with the ETag")
    void headWithoutAMatchAnswers200() throws Exception {
        String tag = currentTag("HEAD");

        HttpResponse<String> plain = send("HEAD", null);
        HttpResponse<String> different = send("HEAD", OTHER_TAG);

        assertThat(plain.statusCode()).isEqualTo(200);
        assertThat(plain.headers().firstValue("ETag")).hasValue(tag);
        assertThat(different.statusCode()).isEqualTo(200);
        assertThat(different.headers().firstValue("ETag")).hasValue(tag);
    }

    // Pins WEB-E2E-CONDITIONALGET-4.
    @Test
    @DisplayName("HEAD with the current tag, *, the weak form and a list holding the tag in the middle each "
            + "answer 304")
    void headWithAMatchAnswers304() throws Exception {
        String tag = currentTag("HEAD");

        HttpResponse<String> exact = send("HEAD", tag);
        HttpResponse<String> star = send("HEAD", "*");
        HttpResponse<String> weak = send("HEAD", "W/" + tag);
        HttpResponse<String> list = send("HEAD", OTHER_TAG + ", " + tag + ", \"yet-another\"");

        assertNotModified(exact, tag);
        assertNotModified(star, tag);
        assertNotModified(weak, tag);
        assertNotModified(list, tag);
    }

    // Pins WEB-E2E-CONDITIONALGET-5.
    @Test
    @DisplayName("the served OpenAPI document lists a 304 response with no content for both routes")
    void theServedDocumentListsA304WithNoContentForBothRoutes() throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + KekropWeb.OPENAPI_DOCUMENT_PATH))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode catalog = new ObjectMapper().readTree(response.body()).path("paths").path("/catalog");
        for (String verb : new String[] {"get", "head"}) {
            JsonNode notModified = catalog.path(verb).path("responses").path("304");
            assertThat(notModified.isMissingNode()).as("a 304 response on %s /catalog", verb).isFalse();
            assertThat(notModified.has("content")).as("content of the 304 on %s /catalog", verb).isFalse();
        }
    }
}
