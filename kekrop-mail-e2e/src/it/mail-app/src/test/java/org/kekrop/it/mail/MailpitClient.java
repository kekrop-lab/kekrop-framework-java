package org.kekrop.it.mail;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jetbrains.annotations.NotNull;

/**
 * A thin client of the real Mailpit's HTTP API (MAIL-E2E-MECHANISM-4): every delivery assertion of this
 * sandbox reads what Mailpit actually received, never an in-process stand-in.
 */
final class MailpitClient {

    private final @NotNull HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final @NotNull ObjectMapper json = new ObjectMapper();
    private final @NotNull String baseUrl;

    MailpitClient(@NotNull MailE2eEnvironment environment) {
        this.baseUrl = "http://" + environment.mailpitHost() + ":" + environment.mailpitHttp() + "/api/v1";
    }

    /** Deletes every message, so a scenario starts from a clean Mailpit (MAIL-E2E-TESTING-2). */
    void deleteAll() {
        send(HttpRequest.newBuilder(URI.create(baseUrl + "/messages")).DELETE());
    }

    /** The summaries of every message Mailpit holds, newest first. */
    @NotNull List<JsonNode> list() {
        JsonNode body = read(send(HttpRequest.newBuilder(URI.create(baseUrl + "/messages?limit=500")).GET()));
        List<JsonNode> messages = new ArrayList<>();
        body.path("messages").forEach(messages::add);
        return messages;
    }

    /** The summary of the message with this subject, when Mailpit holds one. */
    @NotNull Optional<JsonNode> findBySubject(@NotNull String subject) {
        return list().stream().filter(m -> subject.equals(m.path("Subject").asText())).findFirst();
    }

    /** The full message: text and HTML parts, sender, recipients. */
    @NotNull JsonNode message(@NotNull String id) {
        return read(send(HttpRequest.newBuilder(URI.create(baseUrl + "/message/" + id)).GET()));
    }

    /** The header section of a message, name (case-insensitive) to values. */
    @NotNull Map<String, List<String>> headers(@NotNull String id) {
        JsonNode body = read(send(HttpRequest.newBuilder(URI.create(baseUrl + "/message/" + id + "/headers")).GET()));
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        body.fields().forEachRemaining(entry -> {
            List<String> values = new ArrayList<>();
            entry.getValue().forEach(value -> values.add(value.asText()));
            headers.put(entry.getKey(), values);
        });
        return headers;
    }

    private @NotNull String send(@NotNull HttpRequest.Builder request) {
        try {
            HttpResponse<String> response = http.send(request.timeout(Duration.ofSeconds(10)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("Mailpit answered " + response.statusCode() + " to "
                        + response.request().method() + " " + response.request().uri() + ": " + response.body());
            }
            return response.body();
        } catch (IOException e) {
            throw new IllegalStateException("Mailpit HTTP API at " + baseUrl + " is not reachable.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while calling the Mailpit HTTP API.", e);
        }
    }

    private @NotNull JsonNode read(@NotNull String body) {
        try {
            return json.readTree(body);
        } catch (IOException e) {
            throw new IllegalStateException("Mailpit answered a body that is not JSON: " + body, e);
        }
    }
}
