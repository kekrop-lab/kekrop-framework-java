package com.example;

import java.io.IOException;
import java.net.ConnectException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.kekrop.database.testkit.ConnectionSettings;
import org.kekrop.database.testkit.KekropDatabaseExtension;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The root README's first example, run the way the README runs it: the application packaged by
 * {@code package-app} is started as its own process ({@code java -jar target/app/<name>.jar}) against a real
 * PostgreSQL, with the connection given by environment variables, and {@code GET /books/{id}} is called over
 * HTTP. The application stores one book on every start: on a fresh database {@code /books/1} answers {@code 200} and
 * {@code {"id":1,"title":"Dune"}}; an unknown id answers {@code 404}.
 */
class ReadmeExampleIT {

    private static final @NotNull Duration STARTUP_TIMEOUT = Duration.ofSeconds(90);

    @RegisterExtension
    static final KekropDatabaseExtension DATABASE = KekropDatabaseExtension.builder()
            .jdbcUrlVariable("KEKROP_IT_JDBC_URL")
            .userVariable("KEKROP_IT_DB_USER")
            .passwordVariable("KEKROP_IT_DB_PASSWORD")
            .build();

    private Process application;
    private HttpClient client;
    private int port;

    @AfterEach
    void stopApplication() throws InterruptedException {
        if (application != null) {
            application.destroy();
            if (!application.waitFor(30, TimeUnit.SECONDS)) {
                application.destroyForcibly().waitFor();
            }
        }
        if (client != null) {
            client.close();
        }
    }

    @Test
    @DisplayName("on a fresh database GET /books/1 answers 200 and the JSON the README shows, "
            + "the application having created the table and the book itself")
    void theFirstBookIsAnsweredOnAFreshDatabase() throws Exception {
        dropBookTable();
        startApplication();

        HttpResponse<String> response = get("/books/1");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"id\":1,\"title\":\"Dune\"}");
    }

    @Test
    @DisplayName("GET /books/{id} of an id that cannot exist answers 404")
    void anUnknownBookIsNotFound() throws Exception {
        startApplication();

        HttpResponse<String> response = get("/books/999999");

        assertThat(response.statusCode()).isEqualTo(404);
    }

    /** Leaves the database without the table of {@code Book}, so that only the application can create it. */
    private static void dropBookTable() throws SQLException {
        try (Connection connection = DATABASE.settings().openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE kekrop_book");
        }
    }

    private void startApplication() throws Exception {
        port = freePort();
        client = HttpClient.newHttpClient();
        application = launch(DATABASE.settings(), port);
        awaitServer();
    }

    private @NotNull HttpResponse<String> get(@NotNull String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /** Starts the packaged application, as {@code cd target/app && java -jar <name>.jar} does. */
    private static @NotNull Process launch(@NotNull ConnectionSettings settings, int port) throws IOException {
        Path appDirectory = Path.of("target", "app").toAbsolutePath();
        Path jar;
        try (Stream<Path> files = Files.list(appDirectory)) {
            jar = files.filter(f -> f.getFileName().toString().endsWith(".jar")).findFirst().orElseThrow();
        }
        ProcessBuilder builder = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-jar", jar.toString());
        builder.directory(appDirectory.toFile());
        builder.environment().put("DATABASE_URL", settings.jdbcUrl());
        builder.environment().put("DATABASE_USER", settings.user());
        builder.environment().put("DATABASE_PASSWORD", settings.password());
        builder.environment().put("WEB_PORT", Integer.toString(port));
        builder.redirectErrorStream(true);
        builder.redirectOutput(Path.of("target", "readme-app.log").toAbsolutePath().toFile());
        return builder.start();
    }

    /** Waits until the server answers anything at all; it refuses connections until it has started. */
    private void awaitServer() throws Exception {
        long deadline = System.nanoTime() + STARTUP_TIMEOUT.toNanos();
        while (System.nanoTime() < deadline) {
            if (!application.isAlive()) {
                throw new AssertionError("The application stopped with exit code " + application.exitValue()
                        + "; see target/readme-app.log");
            }
            try {
                get("/books/0");
                return;
            } catch (ConnectException e) {
                Thread.sleep(250);
            }
        }
        throw new AssertionError("The application did not answer within " + STARTUP_TIMEOUT);
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
