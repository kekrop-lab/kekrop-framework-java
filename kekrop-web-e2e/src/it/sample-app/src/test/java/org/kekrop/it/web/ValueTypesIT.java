package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.JsonNode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/** Real HTTP and WebSocket oracle for body members of the JDK value types. */
class ValueTypesIT {

    private static final String ID = "123e4567-e89b-12d3-a456-426614174000";

    private static final String MEMBERS = "\"id\":\"" + ID + "\",\"link\":\"https://example.org/a\","
            + "\"locale\":\"fr_FR\",\"currency\":\"EUR\",\"since\":\"2020-01-02T03:04:05Z\"";

    private static final String BOUND = ID + "|https://example.org/a|fr_FR|EUR|1577934245000";

    private final @NotNull HttpClient client = HttpClient.newHttpClient();
    private KekropWeb web;

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
    }

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    private @NotNull HttpResponse<String> post(@NotNull String rawBody) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + "/value-types"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(rawBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    // Pins WEB-HANDLER-BODYTYPES-8.
    @Test
    void theValuesReachTheRouteBound() throws Exception {
        HttpResponse<String> response = post("{" + MEMBERS + "}");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(KekropJson.readValue(response.body(), ValueTypesResult.class).bound()).isEqualTo(BOUND);
    }

    // Pins WEB-HANDLER-BODYTYPES-8.
    @Test
    void aMissingMemberIsRequired() throws Exception {
        HttpResponse<String> response = post("{" + MEMBERS.replace("\"currency\":\"EUR\",", "") + "}");

        assertThat(response.statusCode()).isEqualTo(422);
        JsonNode errors = ProblemBodies.errors(response.body());
        assertThat(errors).hasSize(1);
        assertThat(errors.get(0).get("code").asText()).isEqualTo("REQUIRED");
        assertThat(errors.get(0).get("field").asText()).isEqualTo("currency");
    }

    // Pins WEB-HANDLER-BODYTYPES-9.
    @Test
    void aMalformedOrBlankValueIsAMalformedRequest() throws Exception {
        for (String body : new String[] {
                "{" + MEMBERS.replace(ID, "abc") + "}",
                "{" + MEMBERS.replace(ID, "  ") + "}",
                "{" + MEMBERS.replace("\"EUR\"", "\"  \"") + "}",
                "{" + MEMBERS.replace("\"2020-01-02T03:04:05Z\"", "\"  \"") + "}"}) {
            HttpResponse<String> response = post(body);

            assertThat(response.statusCode()).as(body).isEqualTo(400);
            assertThat(ProblemBodies.code(response.body())).as(body).isEqualTo("MALFORMED_REQUEST");
        }
    }

    // Guard: WEB-HANDLER-BODYTYPES-11 (the socket check is presence-only, so this holds today and must stay).
    @Test
    void aSocketMessageBindsTheValuesAndAValueThatDoesNotBindSendsTheErrorFrame() throws Exception {
        RecordingListener listener = new RecordingListener();
        WebSocket socket = client.newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + web.port() + "/value-types-socket"), listener)
                .get(5, TimeUnit.SECONDS);
        try {
            socket.sendText("{\"type\":\"values\"," + MEMBERS + "}", true).get(5, TimeUnit.SECONDS);
            assertThat(KekropJson.readValue(listener.nextMessage(), ValueTypesResult.class).bound())
                    .isEqualTo(BOUND);

            socket.sendText("{\"type\":\"values\"," + MEMBERS.replace(ID, "abc") + "}", true)
                    .get(5, TimeUnit.SECONDS);
            assertThat(KekropJson.readValue(listener.nextMessage(), ErrorFrame.class).type()).isEqualTo("error");

            socket.sendText("{\"type\":\"values\"," + MEMBERS + "}", true).get(5, TimeUnit.SECONDS);
            assertThat(KekropJson.readValue(listener.nextMessage(), ValueTypesResult.class).bound())
                    .isEqualTo(BOUND);
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);
        }
    }

    private static final class RecordingListener implements WebSocket.Listener {

        private final @NotNull BlockingQueue<String> messages = new LinkedBlockingQueue<>();

        @Override
        public @NotNull CompletionStage<?> onText(@NotNull WebSocket webSocket, @NotNull CharSequence data,
                                                  boolean last) {
            if (last) {
                messages.add(data.toString());
            }
            webSocket.request(1);
            return null;
        }

        @NotNull String nextMessage() throws InterruptedException {
            String message = messages.poll(5, TimeUnit.SECONDS);
            if (message == null) {
                throw new AssertionError("No socket message received within 5 seconds.");
            }
            return message;
        }
    }
}
