package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * The WebSocket half's own end-to-end oracle: a real JDK {@link WebSocket} client against
 * the real, generated {@link GameSocket} dispatcher — path-template + connect-time interceptor
 * binding, {@code @OnMessage} dispatch by the {@code type} label (with the unknown-label error path,
 * connection kept open), {@code @ToSender}/{@code @ToAddress} recipients, address isolation, the fixed
 * {@code @OnOpen} ordering, {@code @OnClose} firing with the closer excluded from its own broadcast,
 * the connect refusal path (a failed handshake, never an opened-then-closed connection, and — — its
 * own machine-readable {@code code}), and unsolicited sending from an ordinary
 * HTTP request.
 */
class GameSocketIT {

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        KekropWebConfig config = KekropWebConfig.builder().port(0).build();
        web = KekropWeb.start(config);
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull URI httpUri(@NotNull String path) {
        return URI.create("http://localhost:" + web.port() + path);
    }

    private @NotNull URI wsUri(@NotNull String path) {
        return URI.create("ws://localhost:" + web.port() + path);
    }

    private @NotNull WebSocket connect(@NotNull String path, @NotNull String bearerToken,
                                        @NotNull RecordingListener listener) throws Exception {
        return client.newWebSocketBuilder().header("Authorization", "Bearer " + bearerToken)
                .buildAsync(wsUri(path), listener).get(5, TimeUnit.SECONDS);
    }

    private static void close(@NotNull WebSocket socket) throws Exception {
        socket.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);
    }

    // Pins WEB-E2E-SAMPLE-7.
    @Test
    void connectingBindsThePathAndTheInterceptorIdentityAndOnOpenFiresToSenderBeforeToAddress() throws Exception {
        RecordingListener listener = new RecordingListener();
        WebSocket socket = connect("/game/42", "alice", listener);
        try {
            GameWelcome welcome = KekropJson.readValue(listener.nextMessage(), GameWelcome.class);
            assertThat(welcome.gameId()).isEqualTo(42);
            assertThat(welcome.player()).isEqualTo("alice");

            GameJoined joined = KekropJson.readValue(listener.nextMessage(), GameJoined.class);
            assertThat(joined.gameId()).isEqualTo(42);
        } finally {
            close(socket);
        }
    }

    // Pins WEB-E2E-SAMPLE-23.
    @Test
    void aMissingAuthorizationHeaderRefusesTheHandshakeItselfRatherThanOpeningAndClosing() throws Exception {
        RecordingListener listener = new RecordingListener();

        Throwable thrown = catchThrowable(
                () -> client.newWebSocketBuilder().buildAsync(wsUri("/game/42"), listener).get(5, TimeUnit.SECONDS));

        assertThat(thrown).isInstanceOf(ExecutionException.class).hasCauseInstanceOf(WebSocketHandshakeException.class);
        WebSocketHandshakeException handshakeFailure = (WebSocketHandshakeException) thrown.getCause();
        assertThat(handshakeFailure.getResponse().statusCode())
                .as("SecuredInterceptor's own @StatusCode(401) on the refusing KekropUnauthorizedException, "
                        + "answered on the handshake's own HTTP response, never an opened-then-closed connection")
                .isEqualTo(401);
        // The JDK WebSocket client's own handshake-failure response DOES carry the real body (verified
        // directly against this exact client - java.net.http.WebSocketHandshakeException#getResponse()
        // is not merely a bare status), so SocketDispatcherGenerator#buildRefusedCatchBlock's own
        // resolved code is reachable from here too, not only from
        // SocketDispatcherGeneratorTest's own hand-built harness.
        String refusalBody = (String) handshakeFailure.getResponse().body();
        assertThat(ProblemBodies.code(refusalBody)).isEqualTo("UNAUTHORIZED");
        assertThat(ProblemBodies.hasErrors(refusalBody)).isFalse();
        assertThat(listener.hasNoFurtherMessageWithin(Duration.ofMillis(200)))
                .as("a refused handshake never opens a connection at all").isTrue();
    }

    // Pins WEB-E2E-SAMPLE-7.
    @Test
    void whoamiMessageReturnsTheSameIdentityTheInterceptorProducedOnceAtConnectTimeAndReachesOnlyTheSender()
            throws Exception {
        RecordingListener listenerA = new RecordingListener();
        WebSocket socketA = connect("/game/1", "bob", listenerA);
        try {
            listenerA.nextMessage(); // welcome(A)
            listenerA.nextMessage(); // joined(A)

            RecordingListener listenerB = new RecordingListener();
            WebSocket socketB = connect("/game/1", "carol", listenerB);
            try {
                listenerB.nextMessage(); // welcome(B)
                listenerB.nextMessage(); // joined(B), sent to B itself too (@ToAddress includes the sender)
                // B's own @OnOpen @ToAddress "joined" also reaches A, who was already connected and
                // registered on this same address - drain it before asserting on the whoami reply.
                listenerA.nextMessage(); // joined(B), observed by A

                socketA.sendText("{\"type\":\"whoami\"}", true).get(5, TimeUnit.SECONDS);

                // A text frame carries no headers of its own - the ONLY way this can equal "bob" is
                // that the interceptor's connect-time result is being read back from the connection,
                // not re-run.
                GameIdentity identity = KekropJson.readValue(listenerA.nextMessage(), GameIdentity.class);
                assertThat(identity.player()).isEqualTo("bob");

                // The negative half of @ToSender: a reply carrying no @ToAddress must reach ONLY the
                // sending connection - B, already open on the SAME address, must observe nothing more.
                assertThat(listenerB.hasNoFurtherMessageWithin(Duration.ofMillis(300)))
                        .as("@ToSender must not leak to another connection open on the same address")
                        .isTrue();
            } finally {
                close(socketB);
            }
        } finally {
            close(socketA);
        }
    }

    // Pins WEB-E2E-SAMPLE-7.
    @Test
    void anUnknownMessageLabelAnswersAnErrorButLeavesTheConnectionOpen() throws Exception {
        RecordingListener listener = new RecordingListener();
        WebSocket socket = connect("/game/2", "carol", listener);
        try {
            listener.nextMessage(); // welcome
            listener.nextMessage(); // joined

            socket.sendText("{\"type\":\"bogus\"}", true).get(5, TimeUnit.SECONDS);
            ErrorFrame error = KekropJson.readValue(listener.nextMessage(), ErrorFrame.class);
            assertThat(error.type()).isEqualTo("error");

            // The connection must still be usable afterward - the "400 logic, not a disconnect" rule.
            socket.sendText("{\"type\":\"whoami\"}", true).get(5, TimeUnit.SECONDS);
            GameIdentity identity = KekropJson.readValue(listener.nextMessage(), GameIdentity.class);
            assertThat(identity.player()).isEqualTo("carol");
        } finally {
            close(socket);
        }
    }

    // Pins WEB-E2E-SAMPLE-7.
    @Test
    void chatBroadcastsToEveryConnectionOnTheSameAddressAndNeverToADifferentOne() throws Exception {
        RecordingListener listenerA = new RecordingListener();
        RecordingListener listenerB = new RecordingListener();
        RecordingListener listenerElsewhere = new RecordingListener();
        WebSocket socketA = connect("/game/9", "a-player", listenerA);
        try {
            listenerA.nextMessage(); // welcome(A)
            listenerA.nextMessage(); // joined(A)

            WebSocket socketB = connect("/game/9", "b-player", listenerB);
            try {
                listenerB.nextMessage(); // welcome(B)
                listenerB.nextMessage(); // joined(B), sent to B itself too (@ToAddress includes the sender)
                // B's own @OnOpen @ToAddress "joined" also reaches A, who was already connected and
                // registered on this same address - drain it before asserting on the chat broadcast.
                listenerA.nextMessage(); // joined(B), observed by A

                WebSocket socketElsewhere = connect("/game/10", "elsewhere-player", listenerElsewhere);
                try {
                    listenerElsewhere.nextMessage(); // welcome(elsewhere)
                    listenerElsewhere.nextMessage(); // joined(elsewhere)

                    socketA.sendText("{\"type\":\"chat\",\"text\":\"hello\"}", true).get(5, TimeUnit.SECONDS);

                    // @ToAddress reaches EVERY connection at the address, sender included.
                    GameChat chatOnA = KekropJson.readValue(listenerA.nextMessage(), GameChat.class);
                    assertThat(chatOnA.text()).isEqualTo("hello");
                    GameChat chatOnB = KekropJson.readValue(listenerB.nextMessage(), GameChat.class);
                    assertThat(chatOnB.text()).isEqualTo("hello");

                    assertThat(listenerElsewhere.hasNoFurtherMessageWithin(Duration.ofMillis(300)))
                            .as("address isolation - a client on /game/10 must never observe /game/9's chat")
                            .isTrue();
                } finally {
                    close(socketElsewhere);
                }
            } finally {
                close(socketB);
            }
        } finally {
            close(socketA);
        }
    }

    // Pins WEB-E2E-SAMPLE-7.
    @Test
    void onCloseFiresAndItsOwnBroadcastExcludesTheConnectionThatJustClosed() throws Exception {
        RecordingListener listenerA = new RecordingListener();
        RecordingListener listenerB = new RecordingListener();
        WebSocket socketA = connect("/game/7", "leaver", listenerA);
        listenerA.nextMessage(); // welcome(A)
        listenerA.nextMessage(); // joined(A)

        WebSocket socketB = connect("/game/7", "stayer", listenerB);
        try {
            listenerB.nextMessage(); // welcome(B)
            listenerB.nextMessage(); // joined(B)
            listenerA.nextMessage(); // joined(B), observed by A

            close(socketA);

            // A has already been removed from the registry by the time @OnClose runs - the broadcast
            // must reach B, and A (already disconnected) can observe nothing at all.
            GameLeft left = KekropJson.readValue(listenerB.nextMessage(), GameLeft.class);
            assertThat(left.gameId()).isEqualTo(7);
            assertThat(listenerA.hasNoFurtherMessageWithin(Duration.ofMillis(300))).isTrue();
        } finally {
            close(socketB);
        }
    }

    // Pins WEB-E2E-SAMPLE-27.
    @Test
    void anOrdinaryHttpRequestPushesAnUnsolicitedEventToEveryConnectionOnTheAddress() throws Exception {
        RecordingListener listener = new RecordingListener();
        WebSocket socket = connect("/game/5", "dm", listener);
        try {
            listener.nextMessage(); // welcome
            listener.nextMessage(); // joined

            HttpResponse<String> response = client.send(HttpRequest.newBuilder(httpUri("/game-admin/5/reveal"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"card\":\"ace-of-spades\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);

            GameRevealed revealed = KekropJson.readValue(listener.nextMessage(), GameRevealed.class);
            assertThat(revealed.gameId()).isEqualTo(5);
            assertThat(revealed.card()).isEqualTo("ace-of-spades");
        } finally {
            close(socket);
        }
    }

    /**
     * Collects every complete text message a connection receives, in order, for a test to poll (the
     * identical pattern {@code kekrop-web-core}'s own {@code KekropSocketEndToEndTest} established).
     */
    private static final class RecordingListener implements WebSocket.Listener {

        private final @NotNull BlockingQueue<String> messages = new LinkedBlockingQueue<>();

        @Override
        public @NotNull CompletionStage<?> onText(@NotNull WebSocket webSocket, @NotNull CharSequence data, boolean last) {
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

        boolean hasNoFurtherMessageWithin(@NotNull Duration duration) {
            try {
                return messages.poll(duration.toMillis(), TimeUnit.MILLISECONDS) == null;
            } catch (InterruptedException e) {
                throw new AssertionError("Interrupted while waiting for no further message.", e);
            }
        }
    }
}
