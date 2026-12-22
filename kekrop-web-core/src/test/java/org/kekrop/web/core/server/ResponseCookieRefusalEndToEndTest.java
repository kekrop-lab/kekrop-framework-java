package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.problem.ProblemDetails;

/**
 * End-to-end oracle for the server-side refusal of a malformed response cookie: the builder validates
 * nothing, Jetty refuses the cookie when the response is written, and the request answers the generic
 * {@code 500}, logged in full, with no {@code Set-Cookie} header.
 *
 * <p>Pins {@code WEB-RESPONSE-13} and {@code WEB-CORE-DISPATCH-16}.
 */
@DisplayName("Refused response cookies")
class ResponseCookieRefusalEndToEndTest {

    private KekropWeb web;
    private HttpClient client;
    private List<String> warnings;

    @BeforeEach
    void startServer() {
        warnings = new CapturingLog().warnings;
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopServer() throws InterruptedException {
        try {
            BoundedHttpClientShutdown.shutdown(client);
        } finally {
            web.close();
        }
    }

    private @NotNull HttpResponse<String> send(@NotNull String name, @NotNull String value)
            throws Exception {
        String query =
                "?name="
                        + URLEncoder.encode(name, StandardCharsets.UTF_8)
                        + "&value="
                        + URLEncoder.encode(value, StandardCharsets.UTF_8);
        return client.send(
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://localhost:"
                                                + web.port()
                                                + EndToEndRouteRegistrar.COOKIE_BY_QUERY_PATH
                                                + query))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("an invalid cookie name is refused: no Set-Cookie and the generic 500")
    void invalidNamesAreRefused() throws Exception {
        for (String name : List.of("", "a b", "a;b", "a=b", "a\rb", "a\nb")) {
            warnings.clear();

            HttpResponse<String> response = send(name, "v");

            assertThat(response.statusCode())
                    .as("name %s", name.replace("\r", "\\r").replace("\n", "\\n"))
                    .isEqualTo(500);
            assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
            assertThat(response.body())
                    .isEqualTo(KekropJson.writeValueAsString(ProblemDetails.internalServerError()));
            assertThat(warnings).hasSize(1);
        }
    }

    @Test
    @DisplayName("an invalid cookie value is refused: no Set-Cookie and the generic 500")
    void invalidValuesAreRefused() throws Exception {
        for (String value :
                List.of("a b", "a;b", "a\\b", "a\"b", "a\rb", "a\nb", "a\u0001b", "café")) {
            warnings.clear();

            HttpResponse<String> response = send("session", value);

            assertThat(response.statusCode())
                    .as("value %s", value.replace("\r", "\\r").replace("\n", "\\n"))
                    .isEqualTo(500);
            assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
            assertThat(response.body())
                    .isEqualTo(KekropJson.writeValueAsString(ProblemDetails.internalServerError()));
            assertThat(warnings).hasSize(1);
        }
    }

    private @NotNull HttpResponse<String> sendPath(@NotNull String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://localhost:"
                                                + web.port()
                                                + EndToEndRouteRegistrar.COOKIE_PATH_BY_QUERY_PATH
                                                + "?path="
                                                + URLEncoder.encode(path, StandardCharsets.UTF_8)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("an invalid cookie path is refused: no Set-Cookie and the generic 500")
    void invalidPathsAreRefused() throws Exception {
        for (String path :
                List.of(
                        "",
                        "auth",
                        "/a;b",
                        "/a b",
                        "/a\tb",
                        "/a\rb",
                        "/a\nb",
                        "/a\u0001b",
                        "/a\u007fb",
                        "/café")) {
            warnings.clear();

            HttpResponse<String> response = sendPath(path);

            assertThat(response.statusCode())
                    .as("path %s", path.replace("\r", "\\r").replace("\n", "\\n"))
                    .isEqualTo(500);
            assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
            assertThat(response.body())
                    .isEqualTo(KekropJson.writeValueAsString(ProblemDetails.internalServerError()));
            assertThat(warnings).hasSize(1);
        }
    }

    @Test
    @DisplayName("a valid cookie path is written unchanged")
    void validPathIsWritten() throws Exception {
        for (String path : List.of("/", "/auth/refresh")) {
            HttpResponse<String> response = sendPath(path);

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().allValues("Set-Cookie").getFirst())
                    .contains("; Path=" + path);
        }
    }

    @Test
    @DisplayName("a quoted value and a value containing a comma are accepted and sent")
    void quotedAndCommaValuesAreAccepted() throws Exception {
        for (Map.Entry<String, String> accepted :
                Map.of("quoted", "\"abc\"", "comma", "a,b").entrySet()) {
            HttpResponse<String> response = send(accepted.getKey(), accepted.getValue());

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().allValues("Set-Cookie")).hasSize(1);
            assertThat(response.headers().allValues("Set-Cookie").getFirst())
                    .startsWith(accepted.getKey() + "=");
        }
    }
}
