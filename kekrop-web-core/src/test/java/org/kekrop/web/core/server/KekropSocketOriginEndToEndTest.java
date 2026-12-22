package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * The end-to-end oracle for {@link org.kekrop.web.core.cors.SocketOriginPolicy} ({@code
 * WEB-CORE-CORS-10}): a real {@link KekropWeb} instance, proving the {@code Origin}
 * check actually reaches the wire and — the point of the test — that a disallowed origin fails AT the
 * handshake (the HTTP response never upgrades) rather than opening a connection that is closed
 * afterward, which would already have handed the client's cookies to the server.
 */
class KekropSocketOriginEndToEndTest {

    private static final @NotNull String ALLOWED_ORIGIN = "https://app.example.com";
    private static final @NotNull String DISALLOWED_ORIGIN = "https://evil.example.com";

    private KekropWeb web;
    private final @NotNull HttpClient client = HttpClient.newHttpClient();

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    private void startServer(@NotNull List<String> corsAllowedOrigins) {
        startServer(corsAllowedOrigins, KekropWebConfig.DEFAULT_TRUSTED_PROXIES);
    }

    private void startServer(
            @NotNull List<String> corsAllowedOrigins, @NotNull List<String> trustedProxies) {
        KekropWebConfig config =
                KekropWebConfig.builder()
                        .port(0)
                        .corsAllowedOrigins(corsAllowedOrigins)
                        .trustedProxies(trustedProxies)
                        .build();
        web = KekropWeb.start(config);
    }

    private @NotNull URI wsUri() {
        return URI.create("ws://localhost:" + web.port() + "/echo/origin-test");
    }

    private @NotNull WebSocket.Builder builder() {
        return client.newWebSocketBuilder();
    }

    @Test
    void anOriginOnTheConfiguredAllowedListConnects() throws Exception {
        startServer(List.of(ALLOWED_ORIGIN));
        RecordingListener listener = new RecordingListener();

        WebSocket socket =
                builder()
                        .header("Origin", ALLOWED_ORIGIN)
                        .buildAsync(wsUri(), listener)
                        .get(5, TimeUnit.SECONDS);
        try {
            assertThat(listener.nextMessage()).isEqualTo("\"welcome:origin-test\"");
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void anOriginNotOnTheConfiguredListIsRefusedAtTheHandshakeItself() {
        startServer(List.of(ALLOWED_ORIGIN));

        Throwable thrown =
                catchThrowable(() ->
                        builder()
                                .header("Origin", DISALLOWED_ORIGIN)
                                .buildAsync(wsUri(), new RecordingListener())
                                .get(5, TimeUnit.SECONDS));

        // "At the handshake itself" is the whole point (the oracle): buildAsync's own future
        // never completes with a WebSocket at all - the HTTP request is answered with a plain,
        // un-upgraded
        // 403 response, carried back as the handshake exception's own response, never a connection
        // that
        // is allowed to open and only closed afterward (by which point cookies would already be
        // sent).
        assertThat(thrown).hasCauseInstanceOf(WebSocketHandshakeException.class);
        WebSocketHandshakeException handshakeFailure =
                (WebSocketHandshakeException) thrown.getCause();
        assertThat(handshakeFailure.getResponse().statusCode()).isEqualTo(403);
    }

    @Test
    void aHandshakeCarryingNoOriginHeaderAtAllConnects() throws Exception {
        startServer(List.of(ALLOWED_ORIGIN));
        RecordingListener listener = new RecordingListener();

        WebSocket socket = builder().buildAsync(wsUri(), listener).get(5, TimeUnit.SECONDS);
        try {
            assertThat(listener.nextMessage()).isEqualTo("\"welcome:origin-test\"");
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void theServersOwnHostConnectsWithNoCorsConfigurationAtAll() throws Exception {
        startServer(KekropWebConfig.DEFAULT_CORS_ALLOWED_ORIGINS);
        RecordingListener listener = new RecordingListener();

        WebSocket socket =
                builder()
                        .header("Origin", "http://localhost:" + web.port())
                        .buildAsync(wsUri(), listener)
                        .get(5, TimeUnit.SECONDS);
        try {
            assertThat(listener.nextMessage()).isEqualTo("\"welcome:origin-test\"");
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);
        }
    }

    /**
     * The end-to-end oracle for a DUPLICATED forwarded-header instance ( review, {@code
     * WEB-CORE-PROXY-7}'s own "a repeated header instance is
     * combined" bullet) — proven over a genuine wire handshake, not merely that
     * {@code TrustedProxyResolver} would combine the right STRING if handed one; the point is that
     * {@code SocketDispatchHandler} actually hands it one, built from every real {@code
     * X-Forwarded-Proto} field instance the handshake carried, never just the first.
     */
    @Test
    void aDuplicatedForwardedProtoHeaderIsCombinedNeverJustTheFirstInstance() throws Exception {
        // Trusts the loopback address regardless of which family the JDK's own WebSocket client
        // happens
        // to connect from when the target is "localhost" - IPv4 or IPv6.
        startServer(KekropWebConfig.DEFAULT_CORS_ALLOWED_ORIGINS, List.of("127.0.0.1", "::1"));
        RecordingListener listener = new RecordingListener();
        String sameHostHttpsOrigin = "https://localhost:" + web.port();

        // Two SEPARATE X-Forwarded-Proto field instances, not one comma-joined value: the first,
        // wrong
        // scheme simulates whatever a spoofed or stale hop might have added; the second is the
        // genuine
        // one the directly-connecting (trusted) proxy itself appended. A single-instance
        // HttpFields#get(String) read would see ONLY "http" (the first instance) as the effective
        // scheme,
        // disagreeing with this Origin's own "https" and refusing the handshake; combining via
        // getCSV
        // reads BOTH instances, and TrustedProxyResolver's own "closest hop" rule (the LAST
        // comma-separated value) resolves to "https" - agreeing with the Origin and connecting.
        WebSocket socket =
                builder()
                        .header("Origin", sameHostHttpsOrigin)
                        .header("X-Forwarded-Proto", "http")
                        .header("X-Forwarded-Proto", "https")
                        .buildAsync(wsUri(), listener)
                        .get(5, TimeUnit.SECONDS);
        try {
            assertThat(listener.nextMessage()).isEqualTo("\"welcome:origin-test\"");
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);
        }
    }

    /** Collects every complete text message a connection receives, in order, for a test to poll. */
    private static final class RecordingListener implements WebSocket.Listener {

        private final @NotNull LinkedBlockingQueue<String> messages = new LinkedBlockingQueue<>();

        @Override
        public @Nullable CompletionStage<?> onText(
                @NotNull WebSocket webSocket, @NotNull CharSequence data, boolean last) {
            if (last) {
                messages.add(data.toString());
            }
            webSocket.request(1);
            // null is the JDK's own documented convention here (WebSocket.Listener#onText), treated
            // as
            // if CompletableFuture.completedFuture(null) had been returned.
            return null;
        }

        @NotNull
        String nextMessage() throws InterruptedException {
            String message = messages.poll(5, TimeUnit.SECONDS);
            if (message == null) {
                throw new AssertionError("No socket message received within 5 seconds.");
            }
            return message;
        }
    }
}
