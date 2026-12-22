package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.problem.ProblemDetails;
import org.kekrop.web.core.route.SocketAddressTable;

/**
 * End-to-end oracle for the socket connection lifecycle seen from a real client: the answers the
 * handshake itself gives (with their problem bodies), what a failing event callback does to a
 * connection, the order of the steps on open, and how a dropped connection ends.
 *
 * <p>Pins {@code WEB-CORE-SOCKET-2}, {@code WEB-CORE-SOCKET-3}, {@code WEB-CORE-SOCKET-4},
 * {@code WEB-CORE-REQUEST-9}.
 *
 * <p>Pins {@code WEB-CORE-SOCKET-14}, {@code WEB-CORE-SOCKET-15}.
 */
@DisplayName("Socket connection lifecycle, end to end")
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class SocketCallbackEndToEndTest {

    private static final String FAILING = "/cb/failing";
    private static final String ATTACH = "/cb/attach";
    private static final String REFUSE = "/cb/refuse";
    private static final String BOOM_ON_CONNECT = "/cb/connect-boom";
    private static final String ORIGIN_OK = "https://app.example.com";
    private static final long DISTINCTIVE_CONFIG_VALUE = 4_242_424L;
    private static final String SERVICE_NAME =
            "META-INF/services/" + KekropSocketRouteRegistrar.class.getName();

    private KekropWeb web;
    private final HttpClient client = HttpClient.newHttpClient();
    private final List<WebSocket> openSockets = new CopyOnWriteArrayList<>();
    private final CapturingLog log = new CapturingLog();

    @AfterEach
    void stopServer() throws InterruptedException {
        try {
            openSockets.forEach(WebSocket::abort);
            BoundedHttpClientShutdown.shutdown(client);
        } finally {
            if (web != null) {
                web.close();
            }
        }
    }

    private void startServer(Path tempDir) throws IOException {
        Path serviceFile = tempDir.resolve("callback-registrar-provider");
        Files.write(serviceFile, List.of(ProbeRegistrar.class.getName()));
        ClassLoader loader =
                new OverrideClassLoader(
                        getClass().getClassLoader(),
                        Map.of(SERVICE_NAME, serviceFile.toUri().toURL()));
        KekropWebConfig config =
                KekropWebConfig.builder()
                        .port(0)
                        .maxUploadSizePerFileBytes(DISTINCTIVE_CONFIG_VALUE)
                        .corsAllowedOrigins(List.of(ORIGIN_OK))
                        .build();
        web = KekropWeb.prepare(config, loader);
        web.open();
    }

    private WebSocket connect(String path, Listener listener) throws Exception {
        WebSocket socket =
                client.newWebSocketBuilder()
                        .header("X-Probe", "p")
                        .header("Cookie", "k=v")
                        .buildAsync(URI.create("ws://localhost:" + web.port() + path), listener)
                        .get(5, TimeUnit.SECONDS);
        openSockets.add(socket);
        return socket;
    }

    /** Sends a raw upgrade request and returns {@code {status line, body}}. */
    private String[] rawUpgrade(String path, String origin) throws Exception {
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(5000);
            socket.getOutputStream()
                    .write(
                            ("GET "
                                            + path
                                            + " HTTP/1.1\r\nHost: localhost:"
                                            + web.port()
                                            + "\r\n"
                                            + "Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n"
                                            + "Sec-WebSocket-Version: 13\r\n"
                                            + (origin == null ? "" : "Origin: " + origin + "\r\n")
                                            + "\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            BufferedInputStream in = new BufferedInputStream(socket.getInputStream());
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            while (!head.toString(StandardCharsets.ISO_8859_1).endsWith("\r\n\r\n")) {
                int next = in.read();
                if (next < 0) {
                    break;
                }
                head.write(next);
            }
            String headers = head.toString(StandardCharsets.ISO_8859_1);
            int length = 0;
            for (String line : headers.split("\r\n")) {
                if (line.toLowerCase().startsWith("content-length:")) {
                    length = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
                }
            }
            String body = new String(in.readNBytes(length), StandardCharsets.UTF_8);
            return new String[] {headers.split("\r\n")[0], body};
        }
    }

    @Test
    @DisplayName(
            "the handshake answers 404, 403, 401 and 500 with the documented RFC 7807 bodies and opens no connection")
    void handshakeAnswers(@TempDir Path tempDir) throws Exception {
        startServer(tempDir);

        String[] unmatched = rawUpgrade("/cb/no-such", null);
        assertThat(unmatched[0]).contains(" 404");
        assertThat(unmatched[1])
                .isEqualTo(
                        KekropJson.writeValueAsString(
                                ProblemDetails.notFound(
                                        "No socket address matches '/cb/no-such'.")));

        String[] forbidden = rawUpgrade(FAILING, "https://evil.example.com");
        assertThat(forbidden[0]).contains(" 403");
        assertThat(forbidden[1])
                .isEqualTo(
                        KekropJson.writeValueAsString(
                                ProblemDetails.of(
                                        403,
                                        "Forbidden",
                                        "Origin 'https://evil.example.com' is not allowed to open a socket connection to this server.",
                                        "FORBIDDEN")));

        String[] refused = rawUpgrade(REFUSE, null);
        assertThat(refused[0]).contains(" 401");
        assertThat(refused[1])
                .isEqualTo(
                        KekropJson.writeValueAsString(
                                ProblemDetails.of(
                                        401, "Unauthorized", "No token.", "UNAUTHORIZED")));

        String[] boom = rawUpgrade(BOOM_ON_CONNECT, null);
        assertThat(boom[0]).contains(" 500");
        assertThat(boom[1])
                .isEqualTo(KekropJson.writeValueAsString(ProblemDetails.internalServerError()));
        assertThat(log.warnings)
                .anyMatch(line -> line.contains("IllegalStateException in socket onConnect"));
        assertThat(ProbeHandler.CONNECT_CALLS.get(REFUSE)).isNotNull();
    }

    @Test
    @DisplayName("onConnect runs once per handshake, before the connection is accepted")
    void onConnectRunsOncePerHandshake(@TempDir Path tempDir) throws Exception {
        startServer(tempDir);
        int before =
                ProbeHandler.CONNECT_CALLS.computeIfAbsent(ATTACH, k -> new AtomicInteger()).get();
        Listener listener = new Listener();

        WebSocket socket = connect(ATTACH, listener);
        try {
            listener.next();
            assertThat(ProbeHandler.CONNECT_CALLS.get(ATTACH).get()).isEqualTo(before + 1);
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    @DisplayName(
            "a failing onOpen, onMessage or onClose is logged and swallowed and the connection stays open")
    void failingCallbacksNeverCloseTheConnection(@TempDir Path tempDir) throws Exception {
        startServer(tempDir);
        Listener listener = new Listener();

        WebSocket socket = connect(FAILING, listener);
        try {
            socket.sendText("hello", true).get(5, TimeUnit.SECONDS);
            assertThat(listener.next()).isEqualTo("\"echo:hello\"");
            socket.sendText("boom", true).get(5, TimeUnit.SECONDS);
            socket.sendText("after", true).get(5, TimeUnit.SECONDS);
            assertThat(listener.next()).isEqualTo("\"echo:after\"");
            assertThat(socket.isInputClosed()).isFalse();
            assertThat(socket.isOutputClosed()).isFalse();
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
        }
        Await.until(
                () -> log.warnings.stream().anyMatch(line -> line.contains("socket onClose")),
                5_000);

        assertThat(log.warnings)
                .anyMatch(line -> line.contains("socket onOpen") && line.contains("open-boom"));
        assertThat(log.warnings)
                .anyMatch(
                        line -> line.contains("socket onMessage") && line.contains("message-boom"));
        assertThat(log.warnings)
                .anyMatch(line -> line.contains("socket onClose") && line.contains("close-boom"));
    }

    @Test
    @DisplayName(
            "on open the connection is registered and carries its values before onOpen runs; the bindings key is left alone")
    void openOrder(@TempDir Path tempDir) throws Exception {
        startServer(tempDir);
        Listener listener = new Listener();

        WebSocket socket = connect(ATTACH + "?x=1", listener);
        try {
            Set<String> messages = new HashSet<>();
            for (int i = 0; i < 5; i++) {
                messages.add(listener.next());
            }

            assertThat(messages)
                    .containsExactlyInAnyOrder(
                            "\"interceptor={who=alice}\"",
                            "\"bindings=null\"",
                            "\"self-broadcast\"",
                            "\"config=" + DISTINCTIVE_CONFIG_VALUE + "\"",
                            "\"request=GET:0:/cb/attach:q=1:h=p:c=v:remote=true:scheme=null\"");
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    @DisplayName(
            "a connection dropped without a close handshake logs a transport warning, is removed and closes once")
    void droppedConnection(@TempDir Path tempDir) throws Exception {
        startServer(tempDir);
        String address = FAILING;
        int before = ProbeHandler.CLOSE_CALLS.get();
        Listener listener = new Listener();
        WebSocket socket = connect(address, listener);
        socket.sendText("hello", true).get(5, TimeUnit.SECONDS);
        listener.next();

        socket.abort();
        Await.until(() -> ProbeHandler.CLOSE_CALLS.get() != before, 5_000);
        Thread.sleep(300);

        assertThat(ProbeHandler.CLOSE_CALLS.get()).isEqualTo(before + 1);
        assertThat(log.warnings)
                .anyMatch(line ->
                        line.contains("WebSocket transport error on address '" + address + "'"));
        KekropWeb.address(address).send("nobody-left");
    }

    public static final class ProbeRegistrar implements KekropSocketRouteRegistrar {
        @Override
        public void register(@NotNull SocketAddressTable.Builder<KekropSocketHandler> sockets) {
            ProbeHandler handler = new ProbeHandler();
            sockets.address(FAILING, handler);
            sockets.address(ATTACH, handler);
            sockets.address(REFUSE, handler);
            sockets.address(BOOM_ON_CONNECT, handler);
        }
    }

    private static final class ProbeHandler implements KekropSocketHandler {

        static final Map<String, AtomicInteger> CONNECT_CALLS =
                new java.util.concurrent.ConcurrentHashMap<>();
        static final AtomicInteger CLOSE_CALLS = new AtomicInteger();
        static final java.util.concurrent.atomic.AtomicReference<KekropSocketConnection>
                LAST_FAILING = new java.util.concurrent.atomic.AtomicReference<>();

        @Override
        public @NotNull SocketConnectOutcome onConnect(@NotNull KekropWebRequest request) {
            CONNECT_CALLS
                    .computeIfAbsent(request.path(), k -> new AtomicInteger())
                    .incrementAndGet();
            return switch (request.path()) {
                case REFUSE ->
                        new SocketConnectOutcome.Refused(
                                ProblemDetails.of(
                                        401, "Unauthorized", "No token.", "UNAUTHORIZED"));
                case BOOM_ON_CONNECT -> throw new IllegalStateException("connect-boom");
                case ATTACH -> new SocketConnectOutcome.Accepted(Map.of("who", "alice"));
                default -> SocketConnectOutcome.Accepted.withNoInterceptorValues();
            };
        }

        @Override
        public void onOpen(
                @NotNull KekropSocketConnection connection, @NotNull KekropWebRequest request) {
            if (connection.address().equals(FAILING)) {
                LAST_FAILING.set(connection);
            }
            if (connection.address().equals(ATTACH)) {
                connection.send(
                        "interceptor="
                                + connection.attachment(
                                        KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY));
                connection.send(
                        "bindings="
                                + connection.attachment(
                                        KekropSocketConnection.FRAMEWORK_BINDINGS_KEY));
                connection.send("config=" + request.config().maxUploadSizePerFileBytes());
                int bodyLength;
                try (java.io.InputStream body = request.body()) {
                    bodyLength = body.readAllBytes().length;
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                connection.send(
                        "request="
                                + request.verb()
                                + ":"
                                + bodyLength
                                + ":"
                                + request.path()
                                + ":q="
                                + request.queryParam("x")
                                + ":h="
                                + request.header("x-probe")
                                + ":c="
                                + request.cookie("k")
                                + ":remote="
                                + !request.remoteAddress().isBlank()
                                + ":scheme="
                                + request.scheme());
                KekropWeb.address(connection.address()).send("self-broadcast");
            }
            if (connection.address().equals(FAILING)) {
                throw new IllegalStateException("open-boom");
            }
        }

        @Override
        public void onMessage(@NotNull KekropSocketConnection connection, @NotNull String message) {
            if (message.equals("boom")) {
                throw new IllegalStateException("message-boom");
            }
            connection.send("echo:" + message);
        }

        @Override
        public void onClose(@NotNull KekropSocketConnection connection) {
            CLOSE_CALLS.incrementAndGet();
            if (connection.address().equals(FAILING)) {
                throw new IllegalStateException("close-boom");
            }
        }
    }

    private static final class Listener implements WebSocket.Listener {
        private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();

        @Override
        public @Nullable CompletionStage<?> onText(
                @NotNull WebSocket webSocket, @NotNull CharSequence data, boolean last) {
            if (last) {
                messages.add(data.toString());
            }
            webSocket.request(1);
            return null;
        }

        String next() throws InterruptedException {
            String message = messages.poll(5, TimeUnit.SECONDS);
            if (message == null) {
                throw new AssertionError("No socket message received within 5 seconds.");
            }
            return message;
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

    @Test
    @DisplayName(
            "a send that fails on a closed session is logged through warn and never throws into the sender")
    void aFailingSessionSendIsLoggedAndDoesNotThrowIntoTheSender(@TempDir Path tempDir)
            throws Exception {
        startServer(tempDir);
        int closesBefore = ProbeHandler.CLOSE_CALLS.get();
        Listener listener = new Listener();
        WebSocket socket = connect(FAILING, listener);
        socket.sendText("hello", true).get(5, TimeUnit.SECONDS);
        listener.next();
        KekropSocketConnection captured = ProbeHandler.LAST_FAILING.get();

        socket.abort();
        Await.until(() -> ProbeHandler.CLOSE_CALLS.get() != closesBefore, 5_000);
        org.assertj.core.api.Assertions.assertThatCode(() -> captured.send("late"))
                .doesNotThrowAnyException();
        Await.until(
                () ->
                        log.warnings.stream()
                                .anyMatch(line ->
                                        line.startsWith(
                                                "Failed to send socket message to address '"
                                                        + FAILING
                                                        + "':")),
                5_000);

        assertThat(log.warnings)
                .anyMatch(line ->
                        line.startsWith(
                                "Failed to send socket message to address '" + FAILING + "':\n"));
    }

    @Test
    @DisplayName(
            "a body that cannot be serialized fails in the caller, before any send is attempted")
    void anUnserializableBodyFailsInTheCaller(@TempDir Path tempDir) throws Exception {
        startServer(tempDir);
        Listener listener = new Listener();
        WebSocket socket = connect(FAILING, listener);
        try {
            socket.sendText("hello", true).get(5, TimeUnit.SECONDS);
            listener.next();
            KekropSocketConnection live = ProbeHandler.LAST_FAILING.get();
            long failuresBefore =
                    log.warnings.stream().filter(line -> line.startsWith("Failed to send")).count();
            Object[] cyclic = new Object[1];
            cyclic[0] = cyclic;

            org.assertj.core.api.Assertions.assertThatThrownBy(() -> live.send(cyclic))
                    .isInstanceOf(org.kekrop.web.core.json.KekropJsonWriteException.class);
            Thread.sleep(200);

            assertThat(
                            log.warnings.stream()
                                    .filter(line -> line.startsWith("Failed to send"))
                                    .count())
                    .isEqualTo(failuresBefore);
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
        }
    }
}
