package org.kekrop.it.outcome;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;
import org.kekrop.web.idempotency.KekropIdempotencyModule;

/**
 * What every suite of this sandbox shares: a real PostgreSQL (the three {@code KEKROP_IT_*} variables, or a
 * container the testkit starts itself), the idempotency module initialised the way the lifecycle initialises it,
 * and a {@link KekropWeb} started in process on an ephemeral port, serving the generated routes of
 * {@link SlotController} and the OpenAPI document. The fixture resets the schema before each test.
 */
abstract class OutcomeE2eSupport {

    static final @NotNull String KEY_TABLE = "kekrop_idempotency_key";

    private static final @NotNull ObjectMapper JSON = new ObjectMapper();

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE = KekropDatabaseExtension.builder()
            .jdbcUrlVariable("KEKROP_IT_JDBC_URL")
            .userVariable("KEKROP_IT_DB_USER")
            .passwordVariable("KEKROP_IT_DB_PASSWORD")
            .build();

    private KekropWeb web;
    private HttpClient client;

    @BeforeEach
    void startApplication() {
        Probes.reset();
        new KekropIdempotencyModule().init(KekropModuleRegistry.builder().build());
        web = KekropWeb.start(KekropWebConfig.builder().port(0).apiDocumentServedOverHttp(true).build());
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopApplication() {
        client.close();
        web.close();
    }

    /** A fresh UUID of version 4, the only kind a key may be. */
    static @NotNull String newKey() {
        return UUID.randomUUID().toString();
    }

    @NotNull URI uri(@NotNull String path) {
        return URI.create("http://localhost:" + web.port() + path);
    }

    /** A {@code POST} of the slot request for {@code slot}; {@code key} goes into {@code Idempotency-Key} when not null. */
    @NotNull HttpResponse<String> reserve(@NotNull String path, @Nullable String key, @NotNull String slot)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(30));
        if (key != null) {
            builder.header("Idempotency-Key", key);
        }
        return client.send(builder.POST(HttpRequest.BodyPublishers.ofString("{\"slot\":\"" + slot + "\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    /** A {@code DELETE} of {@code path}. */
    @NotNull HttpResponse<String> delete(@NotNull String path) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(30)).DELETE().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    /** The OpenAPI document the server serves, read over real HTTP. */
    @NotNull JsonNode servedOpenApi() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri(KekropWeb.OPENAPI_DOCUMENT_PATH)).build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new AssertionError("the OpenAPI document answered " + response.statusCode());
        }
        return JSON.readTree(response.body());
    }

    static @NotNull JsonNode jsonOf(@NotNull HttpResponse<String> response) throws Exception {
        return JSON.readTree(response.body());
    }

    static @Nullable String header(@NotNull HttpResponse<?> response, @NotNull String name) {
        return response.headers().firstValue(name).orElse(null);
    }

    /** The row count of {@code table}, read on a separate connection. */
    static long count(@NotNull String table) {
        try (Connection connection = DATABASE.settings().openConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT count(*) FROM " + table)) {
            rows.next();
            return rows.getLong(1);
        } catch (SQLException e) {
            throw new AssertionError("Count failed for " + table, e);
        }
    }
}
