package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;

/**
 * {@code KekropWebRequest#target()} over real HTTP: the path of the request line as received, with its
 * percent-encoding and trailing slash, then {@code ?} and the raw query string when there is one.
 */
// Pins WEB-CORE-REQUEST-15
@DisplayName("KekropWebRequest.target()")
class RequestTargetEndToEndTest {

    private KekropWeb web;
    private HttpClient client;

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopServer() {
        client.close();
        web.close();
    }

    private @NotNull String targetSeenFor(@NotNull String rawPathAndQuery) throws Exception {
        HttpResponse<String> response =
                client.send(
                        HttpRequest.newBuilder(
                                        URI.create(
                                                "http://localhost:" + web.port() + rawPathAndQuery))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        Map<?, ?> body = KekropJson.readValue(response.body(), Map.class);
        return (String) body.get("target");
    }

    @Test
    @DisplayName(
            "the path keeps its percent-encoding and a query follows after a question mark, untouched")
    void pathAndRawQueryAreKeptAsReceived() throws Exception {
        String target = targetSeenFor("/target-probe/a%20b?q=%41&q=2&flag");

        assertThat(target).isEqualTo("/target-probe/a%20b?q=%41&q=2&flag");
    }

    @Test
    @DisplayName("a request without a query has no question mark")
    void noQueryMeansNoQuestionMark() throws Exception {
        String target = targetSeenFor("/target-probe/plain");

        assertThat(target).isEqualTo("/target-probe/plain");
    }

    @Test
    @DisplayName("a trailing slash is kept")
    void aTrailingSlashIsKept() throws Exception {
        String target = targetSeenFor("/target-probe/plain/");

        assertThat(target).isEqualTo("/target-probe/plain/");
    }

    @Test
    @DisplayName("an encoded non-ASCII character stays encoded, in the path and in the query")
    void anEncodedCharacterStaysEncoded() throws Exception {
        String target = targetSeenFor("/target-probe/caf%C3%A9?name=Zo%C3%AB");

        assertThat(target).isEqualTo("/target-probe/caf%C3%A9?name=Zo%C3%AB");
    }
}
