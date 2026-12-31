package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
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

/**
 * End-to-end oracle of the connection parameter of a socket callback: a real client against
 * {@link SessionSocket}, whose kept connections are closed and sent to by {@link SessionRoutes}.
 */
class SessionSocketIT {

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    // Pins WEB-SOCKET-15, WEB-SOCKET-16, WEB-SOCKET-17.
    @Test
    void anHttpRouteClosesTheChosenKeptConnectionWith4401AndLeavesTheOtherOneOpen() throws Exception {
        Client chosen = connect("signout-chosen");
        Client other = connect("signout-other");
        try {
            int status = send("DELETE", "/session/current", "signout-chosen",
                    HttpRequest.BodyPublishers.noBody());

            assertThat(status).isBetween(200, 299);
            assertThat(chosen.closed()).isEqualTo(new Closed(4401, "Session expired"));
            assertThat(SessionSocket.ended("signout-chosen").poll(5, TimeUnit.SECONDS))
                    .isEqualTo(new SessionEnded(true, null));
            assertThat(SessionSocket.ended("signout-chosen").poll(300, TimeUnit.MILLISECONDS))
                    .as("@OnClose runs once")
                    .isNull();
            assertThat(SessionSocket.openCount("signout-chosen")).isZero();
            assertThat(SessionSocket.openCount("signout-other")).isEqualTo(1);

            send("POST", "/session/notice", "signout-other",
                    HttpRequest.BodyPublishers.ofString("{\"text\":\"still here\"}"));

            assertThat(other.nextText()).isEqualTo("still here");
            assertThat(other.close).isNotDone();
        } finally {
            other.abort();
            chosen.abort();
        }
    }

    // Pins WEB-SOCKET-19.
    @Test
    void aCallbackThatClosedItsOwnConnectionSendsItsReturnValueNowhere() throws Exception {
        Client leaver = connect("logout-user");
        try {
            leaver.socket.sendText("{\"type\":\"logout\"}", true).get(5, TimeUnit.SECONDS);

            assertThat(leaver.closed()).isEqualTo(new Closed(4000, "Logged out"));
            assertThat(leaver.messages)
                    .as("neither the returned value nor an error frame precedes the close")
                    .isEmpty();
        } finally {
            leaver.abort();
        }
    }

    // Pins WEB-SOCKET-19.
    @Test
    void anAddressValueReturnedAfterClosingItsOwnConnectionStillReachesTheOthers() throws Exception {
        Client leaver = connect("farewell-leaver");
        Client stayer = connect("farewell-stayer");
        try {
            leaver.socket.sendText("{\"type\":\"farewell\"}", true).get(5, TimeUnit.SECONDS);

            assertThat(stayer.nextText()).isEqualTo("farewell-leaver left");
            assertThat(leaver.closed()).isEqualTo(new Closed(4000, "Farewell"));
            assertThat(leaver.messages).isEmpty();
        } finally {
            stayer.abort();
            leaver.abort();
        }
    }

    // Pins WEB-SOCKET-20, WEB-SOCKET-21.
    @Test
    void closeAndSendInOnCloseOfAConnectionTheClientClosedDoNothingAndDoNotThrow() throws Exception {
        Client leaver = connect("client-close");
        try {
            leaver.socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(5, TimeUnit.SECONDS);

            assertThat(SessionSocket.ended("client-close").poll(5, TimeUnit.SECONDS))
                    .isEqualTo(new SessionEnded(true, null));
            assertThat(leaver.closed().statusCode())
                    .as("the close in @OnClose does not replace the client's code")
                    .isEqualTo(WebSocket.NORMAL_CLOSURE);
            assertThat(leaver.messages).isEmpty();
        } finally {
            leaver.abort();
        }
    }

    // Pins WEB-SOCKET-20, WEB-SOCKET-21.
    @Test
    void closeAndSendInOnCloseOfADroppedConnectionDoNotThrow() throws Exception {
        Client dropped = connect("client-drop");

        dropped.abort();

        assertThat(SessionSocket.ended("client-drop").poll(5, TimeUnit.SECONDS))
                .isEqualTo(new SessionEnded(true, null));
    }

    /** Opens a connection of {@code user} and waits for the message its {@code @OnOpen} returns. */
    private @NotNull Client connect(@NotNull String user) throws Exception {
        Client opened = new Client();
        opened.socket = client.newWebSocketBuilder().header("Authorization", "Bearer " + user)
                .buildAsync(URI.create("ws://localhost:" + web.port() + "/session"), opened)
                .get(5, TimeUnit.SECONDS);
        assertThat(opened.nextText()).isEqualTo("opened " + user);
        return opened;
    }

    private int send(@NotNull String method, @NotNull String path, @NotNull String user,
                     HttpRequest.@NotNull BodyPublisher body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + path))
                .header("Authorization", "Bearer " + user)
                .header("Content-Type", "application/json")
                .method(method, body)
                .build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private record Closed(int statusCode, @NotNull String reason) {
    }

    private static final class Client implements WebSocket.Listener {

        private final @NotNull BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        private final @NotNull CompletableFuture<Closed> close = new CompletableFuture<>();
        private WebSocket socket;

        @Override
        public CompletionStage<?> onText(@NotNull WebSocket webSocket, @NotNull CharSequence data, boolean last) {
            if (last) {
                messages.add(data.toString());
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(@NotNull WebSocket webSocket, int statusCode, @NotNull String reason) {
            close.complete(new Closed(statusCode, reason));
            return null;
        }

        @NotNull String nextText() throws Exception {
            String message = messages.poll(5, TimeUnit.SECONDS);
            if (message == null) {
                throw new AssertionError("No socket message received within 5 seconds.");
            }
            return KekropJson.readValue(message, SessionNotice.class).text();
        }

        @NotNull Closed closed() throws Exception {
            return close.get(5, TimeUnit.SECONDS);
        }

        void abort() {
            socket.abort();
        }
    }
}
