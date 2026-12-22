package org.kekrop.it.idempotent;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.testkit.KekropDatabaseExtension;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;
import org.kekrop.web.idempotency.KekropIdempotencyModule;

/**
 * What every suite of this sandbox shares: a real PostgreSQL (the three {@code KEKROP_IT_*} variables, or a
 * container the testkit starts itself), the {@code e2e_order} table, the idempotency module initialised the
 * way the lifecycle initialises it, and a {@link KekropWeb} started in process on an ephemeral port that
 * serves the generated routes of {@link OrderController}.
 *
 * <p>The fixture resets the schema before each test, so no test sees another's rows or keys. Counts and
 * reads of the key table go over a separate JDBC connection, so a count taken while a route's transaction is
 * open is a real isolation check.
 */
abstract class IdempotentE2eSupport {

    static final @NotNull String ORIGIN = "https://app.example.com";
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
    void startApplication(KekropDatabase database) {
        database.execute("CREATE TABLE " + Orders.TABLE
                + " (id bigserial PRIMARY KEY, owner text NOT NULL, name text NOT NULL, version int NOT NULL DEFAULT 1)");
        Probes.reset();
        new KekropIdempotencyModule().init(KekropModuleRegistry.builder().build());
        web = KekropWeb.start(KekropWebConfig.builder().port(0).corsAllowedOrigins(List.of(ORIGIN)).build());
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopApplication() {
        Probes.SLOW_RELEASE.get().countDown();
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

    /**
     * A {@code POST} of {@code body} as JSON; {@code user} goes into {@code X-User} and {@code key} into
     * {@code Idempotency-Key}, each only when not {@code null}.
     */
    @NotNull HttpResponse<String> post(@NotNull String path, @Nullable String user, @Nullable String key,
                                       @NotNull String body) throws Exception {
        return client.send(request(path, user, key).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @NotNull HttpResponse<String> patch(@NotNull String path, @Nullable String user, @Nullable String key,
                                        @NotNull String body) throws Exception {
        return client.send(request(path, user, key)
                        .method("PATCH", HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @NotNull HttpResponse<String> put(@NotNull String path, @Nullable String user, @Nullable String key,
                                      @Nullable String ifMatch, @NotNull String body) throws Exception {
        HttpRequest.Builder builder = request(path, user, key);
        if (ifMatch != null) {
            builder.header("If-Match", ifMatch);
        }
        return client.send(builder.PUT(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @NotNull HttpRequest.Builder request(@NotNull String path, @Nullable String user, @Nullable String key) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(30));
        if (user != null) {
            builder.header("X-User", user);
        }
        if (key != null) {
            builder.header("Idempotency-Key", key);
        }
        return builder;
    }

    @NotNull HttpClient client() {
        return client;
    }

    /** The JSON body {@code {"name": name}}. */
    static @NotNull String orderJson(@NotNull String name) {
        return "{\"name\":\"" + name + "\"}";
    }

    /** The {@code code} member of a problem response, or an empty string when there is none. */
    static @NotNull String codeOf(@NotNull HttpResponse<String> response) throws Exception {
        return JSON.readTree(response.body()).path("code").asText();
    }

    static @NotNull JsonNode jsonOf(@NotNull HttpResponse<String> response) throws Exception {
        return JSON.readTree(response.body());
    }

    static @Nullable String header(@NotNull HttpResponse<?> response, @NotNull String name) {
        return response.headers().firstValue(name).orElse(null);
    }

    /** The row count of {@code table}, read on a separate connection. */
    static long count(@NotNull String table) {
        return Long.parseLong(single("SELECT count(*) FROM " + table));
    }

    /** The first column of the first row {@code sql} returns, as text. */
    static @NotNull String single(@NotNull String sql) {
        List<String> values = column(sql);
        if (values.isEmpty()) {
            throw new AssertionError("No row for: " + sql);
        }
        return values.getFirst();
    }

    /** The first column of every row {@code sql} returns, as text. */
    static @NotNull List<String> column(@NotNull String sql) {
        List<String> values = new ArrayList<>();
        try (Connection connection = DATABASE.settings().openConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                values.add(rows.getString(1));
            }
        } catch (SQLException e) {
            throw new AssertionError("Query failed: " + sql, e);
        }
        return values;
    }
}
