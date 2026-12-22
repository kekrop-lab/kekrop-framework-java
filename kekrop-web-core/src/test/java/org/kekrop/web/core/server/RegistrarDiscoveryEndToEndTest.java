package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.route.HttpVerb;
import org.kekrop.web.core.route.RouteTable;
import org.kekrop.web.core.route.SocketAddressTable;

/**
 * Oracle for how the route and socket registrars are discovered through {@code ServiceLoader}: every
 * provider contributes to the one shared builder, and the declared header names of every route registrar
 * are unioned into the single CORS policy.
 *
 * <p>Pins {@code WEB-CORE-REGISTRAR-1}.
 */
@DisplayName("Registrar discovery")
class RegistrarDiscoveryEndToEndTest {

    private static final String ORIGIN = "https://app.example.com";

    private KekropWeb web;

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    private void startWithTwoProvidersOfEach(Path tempDir) throws IOException {
        Path routes = tempDir.resolve("routes");
        Files.write(routes, List.of(FirstRoutes.class.getName(), SecondRoutes.class.getName()));
        Path sockets = tempDir.resolve("sockets");
        Files.write(sockets, List.of(FirstSockets.class.getName(), SecondSockets.class.getName()));
        ClassLoader loader =
                new OverrideClassLoader(
                        getClass().getClassLoader(),
                        Map.of(
                                "META-INF/services/" + KekropWebRouteRegistrar.class.getName(),
                                        routes.toUri().toURL(),
                                "META-INF/services/" + KekropSocketRouteRegistrar.class.getName(),
                                        sockets.toUri().toURL()));
        KekropWebConfig config =
                KekropWebConfig.builder().port(0).corsAllowedOrigins(List.of(ORIGIN)).build();
        web = KekropWeb.prepare(config, loader);
        web.open();
    }

    @Test
    @DisplayName("providers of both registrar kinds all contribute to the one table each")
    void everyProviderContributes(@TempDir Path tempDir) throws Exception {
        startWithTwoProvidersOfEach(tempDir);

        try (HttpClient client = HttpClient.newHttpClient()) {
            for (String path : List.of("/reg/one", "/reg/two")) {
                HttpResponse<String> response =
                        client.send(
                                HttpRequest.newBuilder(
                                                URI.create("http://localhost:" + web.port() + path))
                                        .build(),
                                HttpResponse.BodyHandlers.ofString());
                assertThat(response.statusCode()).as(path).isEqualTo(200);
            }
            for (String path : List.of("/sock/one", "/sock/two")) {
                WebSocket socket =
                        client.newWebSocketBuilder()
                                .buildAsync(
                                        URI.create("ws://localhost:" + web.port() + path),
                                        new WebSocket.Listener() {})
                                .get(5, TimeUnit.SECONDS);
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    @DisplayName(
            "the declared header names of every route registrar are unioned into one allowed-headers set")
    void declaredHeaderNamesAreUnioned(@TempDir Path tempDir) throws Exception {
        startWithTwoProvidersOfEach(tempDir);

        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> preflight =
                    client.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://localhost:" + web.port() + "/reg/one"))
                                    .header("Origin", ORIGIN)
                                    .header("Access-Control-Request-Method", "GET")
                                    .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());

            assertThat(preflight.headers().firstValue("Access-Control-Allow-Headers"))
                    .hasValue("X-First, X-Second");
        }
    }

    @Test
    @DisplayName("declaredHeaderNames() is empty unless a registrar overrides it")
    void declaredHeaderNamesDefaultsToEmpty() {
        KekropWebRouteRegistrar plain = routes -> {};

        assertThat(plain.declaredHeaderNames()).isEmpty();
    }

    public static final class FirstRoutes implements KekropWebRouteRegistrar {
        @Override
        public void register(@NotNull RouteTable.Builder<KekropWebHandler> routes) {
            routes.route("/reg/one", HttpVerb.GET, (request, response) -> response.writeEmpty());
        }

        @Override
        public @NotNull Set<String> declaredHeaderNames() {
            return Set.of("X-First");
        }
    }

    public static final class SecondRoutes implements KekropWebRouteRegistrar {
        @Override
        public void register(@NotNull RouteTable.Builder<KekropWebHandler> routes) {
            routes.route("/reg/two", HttpVerb.GET, (request, response) -> response.writeEmpty());
        }

        @Override
        public @NotNull Set<String> declaredHeaderNames() {
            return Set.of("X-Second");
        }
    }

    private static final class QuietSocketHandler implements KekropSocketHandler {
        @Override
        public void onOpen(
                @NotNull KekropSocketConnection connection, @NotNull KekropWebRequest request) {}

        @Override
        public void onMessage(
                @NotNull KekropSocketConnection connection, @NotNull String message) {}

        @Override
        public void onClose(@NotNull KekropSocketConnection connection) {}
    }

    public static final class FirstSockets implements KekropSocketRouteRegistrar {
        @Override
        public void register(@NotNull SocketAddressTable.Builder<KekropSocketHandler> sockets) {
            sockets.address("/sock/one", new QuietSocketHandler());
        }
    }

    public static final class SecondSockets implements KekropSocketRouteRegistrar {
        @Override
        public void register(@NotNull SocketAddressTable.Builder<KekropSocketHandler> sockets) {
            sockets.address("/sock/two", new QuietSocketHandler());
        }
    }

    private static final class OverrideClassLoader extends ClassLoader {
        private final Map<String, URL> overrides;

        OverrideClassLoader(ClassLoader parent, Map<String, URL> overrides) {
            super(parent);
            this.overrides = overrides;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            URL override = overrides.get(name);
            if (override != null) {
                return Collections.enumeration(Collections.singletonList(override));
            }
            return super.getResources(name);
        }
    }
}
