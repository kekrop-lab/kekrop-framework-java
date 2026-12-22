package org.kekrop.web.core.server;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.assertj.core.api.SoftAssertions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * A request body carrying a non-string JSON token where an {@code Instant}/{@code LocalDate} is expected is the
 * client's fault: it answers {@code 400 MALFORMED_REQUEST}, never a {@code 500} from a
 * {@code NullPointerException} in the deserializer.
 *
 * <p>Pins {@code WEB-CORE-JSON-2}, {@code WEB-CORE-JSON-6}, {@code WEB-CORE-EXCEPTION-4}.
 */
class NonStringDateBodyEndToEndTest {

    private KekropWeb web;
    private HttpClient client;

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull HttpResponse<String> post(@NotNull String json) throws Exception {
        return postTo(EndToEndRouteRegistrar.DATES_BODY_PATH, json);
    }

    private @NotNull HttpResponse<String> postTo(@NotNull String path, @NotNull String json)
            throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static final List<String> NON_STRING_TOKENS =
            List.of("{\"a\":1}", "{}", "[]", "123", "1.5", "true", "false");

    private static final List<String> NON_STRING_ROOT_TOKENS =
            List.of("{\"a\":1}", "{}", "[]", "[\"2024-01-31\"]", "123", "1.5", "true", "false");

    @Test
    void aNonStringRootBodyWhereAnInstantIsExpectedAnswers400MalformedRequest() throws Exception {
        SoftAssertions softly = new SoftAssertions();
        for (String token : NON_STRING_ROOT_TOKENS) {
            HttpResponse<String> response = postTo(EndToEndRouteRegistrar.INSTANT_BODY_PATH, token);

            softly.assertThat(response.statusCode()).as("root Instant: " + token).isEqualTo(400);
            softly.assertThat(response.body())
                    .as("root Instant: " + token)
                    .contains("MALFORMED_REQUEST");
        }
        softly.assertAll();
    }

    @Test
    void aNonStringRootBodyWhereALocalDateIsExpectedAnswers400MalformedRequest() throws Exception {
        SoftAssertions softly = new SoftAssertions();
        for (String token : NON_STRING_ROOT_TOKENS) {
            HttpResponse<String> response =
                    postTo(EndToEndRouteRegistrar.LOCAL_DATE_BODY_PATH, token);

            softly.assertThat(response.statusCode()).as("root LocalDate: " + token).isEqualTo(400);
            softly.assertThat(response.body())
                    .as("root LocalDate: " + token)
                    .contains("MALFORMED_REQUEST");
        }
        softly.assertAll();
    }

    @Test
    void aNonStringTokenWhereAnInstantIsExpectedAnswers400MalformedRequest() throws Exception {
        SoftAssertions softly = new SoftAssertions();
        for (String token : NON_STRING_TOKENS) {
            HttpResponse<String> response = post("{\"at\":" + token + "}");

            softly.assertThat(response.statusCode()).as("at: " + token).isEqualTo(400);
            softly.assertThat(response.body()).as("at: " + token).contains("MALFORMED_REQUEST");
        }
        softly.assertAll();
    }

    @Test
    void aNonStringTokenWhereALocalDateIsExpectedAnswers400MalformedRequest() throws Exception {
        SoftAssertions softly = new SoftAssertions();
        for (String token : NON_STRING_TOKENS) {
            HttpResponse<String> response = post("{\"on\":" + token + "}");

            softly.assertThat(response.statusCode()).as("on: " + token).isEqualTo(400);
            softly.assertThat(response.body()).as("on: " + token).contains("MALFORMED_REQUEST");
        }
        softly.assertAll();
    }
}
