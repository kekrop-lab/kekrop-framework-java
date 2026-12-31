package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * The wire-level oracle for {@link SocketConnectionRegistry}'s/{@link SocketDispatchHandler}'s own
 * WebSocket metrics: the open-connections gauge moves on connect and
 * close, and the message in/out counters move on send/receive — exercised over a real, started
 * {@link KekropWeb} instance and {@link EndToEndSocketRegistrar}'s echo address, the socket-half sibling
 * of {@link WebMetricsEndToEndTest}. Every assertion is a DELTA against a baseline read before the
 * exercised action, never an absolute value — {@link KekropMetrics#scrape()} is a JVM-wide, cumulative
 * registry every other test in this module also writes to.
 *
 * <p>Pins {@code WEB-CORE-METRICS-6}, {@code WEB-CORE-SOCKET-21}, {@code WEB-CORE-SOCKET-23}.
 */
class SocketMetricsEndToEndTest {

    private KekropWeb web;
    private HttpClient client;

    @BeforeEach
    void startServer() {
        KekropWebConfig config = KekropWebConfig.builder().port(0).build();
        web = KekropWeb.start(config);
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull URI wsUri(@NotNull String pathAndQuery) {
        return URI.create("ws://localhost:" + web.port() + pathAndQuery);
    }

    private @NotNull WebSocket connect(
            @NotNull String pathAndQuery, @NotNull RecordingListener listener) throws Exception {
        return client.newWebSocketBuilder()
                .buildAsync(wsUri(pathAndQuery), listener)
                .get(5, TimeUnit.SECONDS);
    }

    private static void close(@NotNull WebSocket socket) throws Exception {
        socket.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);
    }

    @Test
    void connectingIncrementsOpenConnectionsAndClosingReturnsItToBaseline() throws Exception {
        double baseline = currentValue("ws_connections_active");
        RecordingListener listener = new RecordingListener();
        WebSocket socket = connect("/echo/508-open-connections", listener);
        listener.nextMessage(); // the welcome message from onOpen

        assertThat(currentValue("ws_connections_active")).isEqualTo(baseline + 1.0);

        close(socket);

        assertThat(awaitValue("ws_connections_active", baseline, 5_000)).isTrue();
    }

    @Test
    void sendingAndReceivingAMessageIncrementsTheInAndOutCounters() throws Exception {
        RecordingListener listener = new RecordingListener();
        WebSocket socket = connect("/echo/508-messages", listener);
        listener.nextMessage(); // the welcome message from onOpen (one "out")

        double inBefore = currentValue("ws_messages_in_total");
        double outBefore = currentValue("ws_messages_out_total");

        socket.sendText("ping", true).get(5, TimeUnit.SECONDS);
        assertThat(listener.nextMessage()).isEqualTo("\"echo:ping\"");

        assertThat(awaitValue("ws_messages_in_total", inBefore + 1.0, 2_000)).isTrue();
        assertThat(awaitValue("ws_messages_out_total", outBefore + 1.0, 2_000)).isTrue();

        close(socket);
    }

    @Test
    void aServerCloseLowersTheOpenConnectionsAtTheCallAndOnlyOnce() throws Exception {
        String address = "/echo/metrics-server-close";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        double baseline = currentValue("ws_connections_active");
        try (RawWebSocketClient raw = RawWebSocketClient.connect(web.port(), address)) {
            raw.read(); // the welcome message from onOpen
            KekropSocketConnection connection = probe.opened.get(10, TimeUnit.SECONDS);
            assertThat(currentValue("ws_connections_active")).isEqualTo(baseline + 1.0);

            connection.close(4000, "done");

            // The client has not answered, so the connection has not ended yet.
            assertThat(currentValue("ws_connections_active")).isEqualTo(baseline);
            raw.read(); // the close frame
            raw.sendClose(4000);
            assertThat(probe.closed.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(currentValue("ws_connections_active")).isEqualTo(baseline);
        } finally {
            EndToEndSocketRegistrar.PROBES.remove(address);
        }
    }

    @Test
    void aSendAfterAServerCloseIsNotCountedAndALateClientMessageStillCountsAsReceived()
            throws Exception {
        String address = "/echo/metrics-after-close";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        CapturingLog log = new CapturingLog();
        try (RawWebSocketClient raw = RawWebSocketClient.connect(web.port(), address)) {
            raw.read(); // the welcome message from onOpen
            KekropSocketConnection connection = probe.opened.get(10, TimeUnit.SECONDS);
            double inBefore = currentValue("ws_messages_in_total");
            double outBefore = currentValue("ws_messages_out_total");

            connection.close(4000, "done");
            connection.send("after-close");
            KekropWeb.address(address).send("to-the-address");
            raw.read(); // the close frame
            raw.sendText("late");
            raw.sendClose(4000);
            assertThat(probe.closed.await(10, TimeUnit.SECONDS)).isTrue();

            assertThat(currentValue("ws_messages_out_total")).isEqualTo(outBefore);
            assertThat(currentValue("ws_messages_in_total")).isEqualTo(inBefore + 1.0);
            assertThat(probe.received).isEmpty();
            assertThat(log.warnings).noneMatch(line -> line.contains(address));
        } finally {
            EndToEndSocketRegistrar.PROBES.remove(address);
        }
    }

    private static EndToEndSocketRegistrar.@NotNull Probe probe(@NotNull String address) {
        EndToEndSocketRegistrar.Probe probe = new EndToEndSocketRegistrar.Probe();
        EndToEndSocketRegistrar.PROBES.put(address, probe);
        return probe;
    }

    @SuppressWarnings("BusyWait")
    private static boolean awaitValue(
            @NotNull String metricName, double expected, long timeoutMillis)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMillis * 1_000_000L;
        while (true) {
            if (currentValue(metricName) == expected) {
                return true;
            }
            if (System.nanoTime() > deadline) {
                return false;
            }
            Thread.sleep(10);
        }
    }

    /**
     * Parses the numeric value right after the untagged metric name {@code metricName} in {@link
     * KekropMetrics#scrape()}'s own current text — {@code 0.0} when it is not present at all yet.
     * Anchored to the START of a LINE ({@code ^}/{@code $}, {@link Pattern#MULTILINE}) so this only ever
     * matches a genuine sample line, never a {@code # HELP}/{@code # TYPE} comment carrying the same name
     * as a substring.
     */
    private static double currentValue(@NotNull String metricName) {
        Pattern pattern =
                Pattern.compile("^" + Pattern.quote(metricName) + " (\\S+)$", Pattern.MULTILINE);
        Matcher matcher = pattern.matcher(KekropMetrics.scrape());
        if (!matcher.find()) {
            return 0.0;
        }
        return Double.parseDouble(matcher.group(1));
    }

    /**
     * Collects every complete text message a connection receives, in order — the identical fixture
     * {@link KekropSocketEndToEndTest} already uses, duplicated here (rather than shared) since it is
     * private to that class.
     */
    private static final class RecordingListener implements WebSocket.Listener {

        private final @NotNull BlockingQueue<String> messages = new LinkedBlockingQueue<>();

        @Override
        public @Nullable CompletionStage<?> onText(
                @NotNull WebSocket webSocket, @NotNull CharSequence data, boolean last) {
            if (last) {
                messages.add(data.toString());
            }
            webSocket.request(1);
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
