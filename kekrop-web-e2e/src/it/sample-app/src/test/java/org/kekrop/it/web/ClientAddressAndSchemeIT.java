package org.kekrop.it.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * The real-HTTP/WebSocket oracle for the trusted-proxy client-address/scheme resolution — proving
 * the SAME wiring {@code kekrop-web-core}'s own unit-level oracles ({@code
 * TrustedProxyResolverTest}, {@code TrustedProxyHeaderCombiningEndToEndTest}, {@code
 * KekropSocketOriginEndToEndTest}, {@code RequestDispatchHandlerAccessLogClientAddressEndToEndTest}) already
 * establish, but reached through a REAL {@code kekrop-maven-plugin}-generated dispatcher/socket dispatcher
 * ({@link ClientAddressController}/{@link ClientAddressSocket}) rather than a hand-registered route table.
 * The test client always connects from the loopback address, so {@code web.trusted-proxies=127.0.0.1}
 * (plus {@code ::1}, since the JDK's own HTTP/WebSocket clients may connect over either IPv4 or IPv6 for
 * {@code localhost}) makes it a trusted, directly-connecting proxy.
 *
 * <p>Five scenarios, matching this Task's own "what is proven" list (WEB-E2E-SAMPLE-21 and
 * WEB-E2E-SAMPLE-22 name them by this class's own method names):
 * <ol>
 *   <li>default config: a spoofed {@code X-Forwarded-For} is ignored entirely, {@code @ClientIp} sees
 *       the socket peer;</li>
 *   <li>a trusted proxy: the spoofable leftmost {@code X-Forwarded-For} value is never taken, and
 *       {@code Forwarded} wins over {@code X-Forwarded-For} whenever both are present;</li>
 *   <li>the access log line ({@code WEB-CORE-DISPATCH-10}) carries the SAME
 *       resolved address, in both the default and trusted-proxy cases;</li>
 *   <li>the effective scheme resolved behind a trusted proxy narrows {@code SocketOriginPolicy}'s
 *       same-origin check (D33/D42): a scheme-mismatched {@code Origin} is refused once trusted, and the
 *       identical mismatch is harmless (the header changes nothing) while untrusted;</li>
 *   <li>a WebSocket connect-time {@code @OnOpen} callback sees the identical resolved address the HTTP
 *       half does.</li>
 * </ol>
 */
class ClientAddressAndSchemeIT {

    private static final @NotNull String SPOOFED_ADDRESS = "203.0.113.99";
    private static final @NotNull String GENUINE_CLIENT_ADDRESS = "198.51.100.7";
    private static final @NotNull List<String> TRUSTED_LOOPBACK = List.of("127.0.0.1", "::1");

    private static final long ACCESS_LINE_WAIT_SECONDS = 5;
    private static final long ACCESS_LINE_POLL_MILLIS = 10;

    private @Nullable KekropWeb web;
    private @Nullable CapturingLog capture;
    private final @NotNull HttpClient httpClient = HttpClient.newHttpClient();

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
        if (capture != null) {
            capture.close();
        }
    }

    // Pins WEB-E2E-SAMPLE-21.
    /** Scenario 1 (+ half of scenario 3): default config ignores a spoofed forwarded-for header. */
    @Test
    void defaultConfigIgnoresASpoofedForwardedForHeaderAndLogsThePeerAddress() throws Exception {
        CapturingLog log = capture = new CapturingLog();
        web = KekropWeb.start(config(List.of()));

        HttpResponse<String> response = httpClient.send(
                HttpRequest.newBuilder(uri("/client-address")).header("X-Forwarded-For", SPOOFED_ADDRESS).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        String peerAddress = readAddress(response);
        assertThat(peerAddress)
                .as("no trusted-proxies entry configured - the spoofed header must be ignored entirely")
                .isNotEqualTo(SPOOFED_ADDRESS);

        String line = findAccessLineFor(log, "/client-address", 0);
        assertThat(line)
                .as("the access log carries the SAME resolved address @ClientIp just saw")
                .contains("[client: " + peerAddress + "]")
                .doesNotContain(SPOOFED_ADDRESS);
    }

    // Pins WEB-E2E-SAMPLE-21.
    /** Scenario 2 (+ the other half of scenario 3): a trusted proxy resolves the genuine address. */
    @Test
    void aTrustedProxyResolvesTheGenuineAddressForwardedWinsOverXForwardedForAndTheAccessLogAgrees() throws Exception {
        CapturingLog log = capture = new CapturingLog();
        web = KekropWeb.start(config(TRUSTED_LOOPBACK));

        HttpResponse<String> spoofedLeftmost = httpClient.send(
                HttpRequest.newBuilder(uri("/client-address"))
                        .header("X-Forwarded-For", "6.6.6.6, " + GENUINE_CLIENT_ADDRESS)
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(readAddress(spoofedLeftmost))
                .as("the spoofable leftmost X-Forwarded-For value is never taken")
                .isEqualTo(GENUINE_CLIENT_ADDRESS);
        // Awaited before the next request so the two lines arrive in request order and each is asserted on its own.
        String xForwardedForLine = findAccessLineFor(log, "/client-address", 0);

        HttpResponse<String> forwardedWins = httpClient.send(
                HttpRequest.newBuilder(uri("/client-address"))
                        .header("X-Forwarded-For", SPOOFED_ADDRESS)
                        .header("Forwarded", "for=" + GENUINE_CLIENT_ADDRESS)
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(readAddress(forwardedWins))
                .as("Forwarded is preferred over X-Forwarded-For whenever present at all, never combined with it")
                .isEqualTo(GENUINE_CLIENT_ADDRESS);

        String forwardedLine = findAccessLineFor(log, "/client-address", 1);

        assertThat(xForwardedForLine)
                .as("the access log carries the SAME trusted-proxy-resolved address for the X-Forwarded-For request")
                .contains("[client: " + GENUINE_CLIENT_ADDRESS + "]")
                .doesNotContain("6.6.6.6");
        assertThat(forwardedLine)
                .as("the access log carries the SAME trusted-proxy-resolved address for the Forwarded request")
                .contains("[client: " + GENUINE_CLIENT_ADDRESS + "]")
                .doesNotContain(SPOOFED_ADDRESS);
    }

    // Pins WEB-E2E-SAMPLE-22.
    /** Scenario 4, positive half: a trusted proxy's resolved scheme narrows the same-origin check. */
    @Test
    void aTrustedProxysForwardedProtoNarrowsTheSocketOriginCheckToTheMatchingScheme() throws Exception {
        web = KekropWeb.start(config(TRUSTED_LOOPBACK));
        String sameHostHttpsOrigin = "https://localhost:" + web.port();

        // TrustedProxyResolver only reads X-Forwarded-Proto alongside an address-forwarding header
        // (Forwarded or X-Forwarded-For) - the identical hop that is itself declaring the scheme, per
        // D42's own algorithm - so a genuine proxy's own address is sent here too, exactly as a real
        // nginx/Tomcat-style deployment would send both together.
        WebSocket accepted = wsBuilder()
                .header("Origin", sameHostHttpsOrigin).header("X-Forwarded-For", GENUINE_CLIENT_ADDRESS)
                .header("X-Forwarded-Proto", "https")
                .buildAsync(wsUri(), new RecordingListener()).get(5, TimeUnit.SECONDS);
        accepted.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);

        String sameHostHttpOrigin = "http://localhost:" + web.port();
        Throwable refused = catchThrowable(() -> wsBuilder()
                .header("Origin", sameHostHttpOrigin).header("X-Forwarded-For", GENUINE_CLIENT_ADDRESS)
                .header("X-Forwarded-Proto", "https")
                .buildAsync(wsUri(), new RecordingListener()).get(5, TimeUnit.SECONDS));

        // The scheme-mismatched Origin ("http" against the trusted proxy's own declared "https") is
        // refused AT the handshake itself, never a connection opened and closed afterward - the identical
        // "at the handshake itself" property KekropSocketOriginEndToEndTest already establishes for a
        // disallowed cross-origin case.
        assertThat(refused).hasCauseInstanceOf(WebSocketHandshakeException.class);
        WebSocketHandshakeException handshakeFailure = (WebSocketHandshakeException) refused.getCause();
        assertThat(handshakeFailure.getResponse().statusCode()).isEqualTo(403);
    }

    // Pins WEB-E2E-SAMPLE-22.
    /** Scenario 4, negative half: with no trusted proxy, the SAME scheme-mismatched header is inert. */
    @Test
    void withNoTrustedProxyConfiguredTheForwardedProtoHeaderChangesNothing() throws Exception {
        web = KekropWeb.start(config(List.of()));
        String sameHostHttpOrigin = "http://localhost:" + web.port();

        // The identical scheme-mismatched X-Forwarded-For/X-Forwarded-Proto pair the sibling test above
        // proves is REFUSED once the peer is trusted connects here without issue - with no
        // trusted-proxies entry the socket peer is never trusted, so neither header is ever read, the
        // resolved scheme stays null, and SocketOriginPolicy's original, scheme-ignoring same-origin rule
        // (WEB-HANDLER-ERRORHEADERS-1) applies unchanged.
        WebSocket socket = wsBuilder()
                .header("Origin", sameHostHttpOrigin).header("X-Forwarded-For", GENUINE_CLIENT_ADDRESS)
                .header("X-Forwarded-Proto", "https")
                .buildAsync(wsUri(), new RecordingListener()).get(5, TimeUnit.SECONDS);
        socket.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);
    }

    // Pins WEB-E2E-SAMPLE-21.
    /** Scenario 5: the WebSocket connect-time callback sees the identical resolved address. */
    @Test
    void aWebSocketConnectTimeCallbackSeesTheSameResolvedAddress() throws Exception {
        web = KekropWeb.start(config(TRUSTED_LOOPBACK));
        RecordingListener listener = new RecordingListener();

        WebSocket socket = wsBuilder()
                .header("X-Forwarded-For", SPOOFED_ADDRESS + ", " + GENUINE_CLIENT_ADDRESS)
                .buildAsync(wsUri(), listener).get(5, TimeUnit.SECONDS);
        try {
            ClientAddressResult welcome = KekropJson.readValue(listener.nextMessage(), ClientAddressResult.class);
            assertThat(welcome.remoteAddress())
                    .as("the connect-time @ClientIp binding sees the SAME resolved address the HTTP half does")
                    .isEqualTo(GENUINE_CLIENT_ADDRESS);
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);
        }
    }

    private @NotNull URI uri(@NotNull String path) {
        return URI.create("http://localhost:" + port() + path);
    }

    private @NotNull URI wsUri() {
        return URI.create("ws://localhost:" + port() + "/client-address-socket");
    }

    private int port() {
        return Objects.requireNonNull(web, "web must be started first").port();
    }

    private @NotNull WebSocket.Builder wsBuilder() {
        return httpClient.newWebSocketBuilder();
    }

    private static @NotNull String readAddress(@NotNull HttpResponse<String> response) {
        return KekropJson.readValue(response.body(), ClientAddressResult.class).remoteAddress();
    }

    private static @NotNull KekropWebConfig config(@NotNull List<String> trustedProxies) {
        return KekropWebConfig.builder().port(0).trustedProxies(trustedProxies).build();
    }

    /**
     * Finds the access-log line this test's own request produced, identified by the exact path this
     * scenario expects and by {@code occurrence} (zero-based) among the lines for that path, so each of
     * several sequential requests to one path gets its own line - never merely "the last line", since {@code KekropWeb.start} itself writes an
     * unrelated startup line to the same log first.
     *
     * <p>WEB-CORE-DISPATCH-10 writes the line from Jetty's completion callback, which may run after the
     * client already holds the response, so the line is awaited by polling until a deadline rather than
     * read once. {@link CapturingLog#infos} is a copy-on-write list, so reading it here while the server
     * thread appends is safe.
     */
    private static @NotNull String findAccessLineFor(@NotNull CapturingLog log, @NotNull String path,
                                                      int occurrence) throws InterruptedException {
        long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(ACCESS_LINE_WAIT_SECONDS);
        while (true) {
            int seen = 0;
            for (String line : log.infos) {
                if (line.contains(path) && seen++ == occurrence) {
                    return line;
                }
            }
            if (System.nanoTime() >= deadlineNanos) {
                throw new AssertionError("no access-log line #" + occurrence + " found for path '"
                        + path + "' among: " + log.infos);
            }
            Thread.sleep(ACCESS_LINE_POLL_MILLIS);
        }
    }

    /**
     * Records every INFO line the {@code kekrop-web-core} loggers write through {@code KekropLogger}, for
     * direct assertion. Jetty brings {@code slf4j-api}, so {@code KekropLogger} resolves to SLF4J; the
     * sandbox's test-scope {@code slf4j-jdk14} binding hands the lines to {@code java.util.logging}, where
     * this handler on the {@code org.kekrop.web.core} logger reads them.
     */
    private static final class CapturingLog {
        private static final Logger MODULE_LOGGER = Logger.getLogger("org.kekrop.web.core");

        /** Marks an access-log line ({@code <METHOD> <path> -> <status> ...}, WEB-CORE-DISPATCH-10). */
        private static final String ACCESS_LINE_MARKER = " -> ";

        /**
         * Forced interleaving for Task #827: WEB-CORE-DISPATCH-10 writes the access line from the response's
         * completion callback, which may run after the client already holds the response. Production hits that
         * order only intermittently; this delay makes it the rule, so a test that reads the capture right after
         * the client call returns fails every time instead of once in a while. It is fault injection, not a
         * wait: a test must wait for the line deterministically.
         */
        private static final long LATE_LINE_DELAY_MILLIS = 750;

        final List<String> infos = new CopyOnWriteArrayList<>();
        private final Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                int level = record.getLevel().intValue();
                if (level >= Level.INFO.intValue() && level < Level.WARNING.intValue()) {
                    if (record.getMessage().contains(ACCESS_LINE_MARKER)) {
                        landAfterTheClientHasTheResponse();
                    }
                    infos.add(record.getMessage());
                }
            }

            @Override
            public void flush() {
                // Nothing buffered.
            }

            @Override
            public void close() {
                // Nothing to release.
            }
        };

        CapturingLog() {
            MODULE_LOGGER.addHandler(handler);
        }

        private static void landAfterTheClientHasTheResponse() {
            try {
                Thread.sleep(LATE_LINE_DELAY_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        void close() {
            MODULE_LOGGER.removeHandler(handler);
        }
    }

    /** Collects every complete text message a connection receives, in order, for a test to poll. */
    private static final class RecordingListener implements WebSocket.Listener {

        private final @NotNull LinkedBlockingQueue<String> messages = new LinkedBlockingQueue<>();

        @Override
        public @Nullable CompletionStage<?> onText(@NotNull WebSocket webSocket, @NotNull CharSequence data,
                                                    boolean last) {
            if (last) {
                messages.add(data.toString());
            }
            webSocket.request(1);
            // null is the JDK's own documented convention here (WebSocket.Listener#onText), treated as
            // if CompletableFuture.completedFuture(null) had been returned.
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
