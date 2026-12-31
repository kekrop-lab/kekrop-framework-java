package org.kekrop.it.web;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;

/** End-to-end oracle of the keep-alive that {@link KeepAliveSocket} switches on with {@code @Socket}. */
@Timeout(90)
class KeepAliveSocketIT {

    private static final int OPCODE_TEXT = 0x1;
    private static final int OPCODE_CLOSE = 0x8;
    private static final int OPCODE_PING = 0x9;

    private KekropWeb web;

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    // Pins WEB-HANDLER-SOCKET-20, WEB-SOCKET-24.
    @Test
    void aClientThatAnswersNoPingIsClosedWithTheDeclaredCodeAndOnCloseRunsOnce() throws Exception {
        try (java.net.Socket tcp = new java.net.Socket(InetAddress.getLoopbackAddress(), web.port())) {
            tcp.setSoTimeout(30_000);
            DataInputStream in = new DataInputStream(tcp.getInputStream());
            upgrade(tcp, in, "keep-alive-silent");
            assertThat(readFrame(in).opcode()).isEqualTo(OPCODE_TEXT);

            int pings = 0;
            Frame frame = readFrame(in);
            while (frame.opcode() == OPCODE_PING) {
                pings++;
                frame = readFrame(in);
            }

            assertThat(pings).isPositive();
            assertThat(frame.opcode()).isEqualTo(OPCODE_CLOSE);
            assertThat(frame.closeStatus()).isEqualTo(4123);
        }
        BlockingQueue<String> ended = KeepAliveSocket.ended("keep-alive-silent");
        assertThat(ended.poll(20, TimeUnit.SECONDS)).isEqualTo("keep-alive-silent");
        assertThat(ended.poll(2, TimeUnit.SECONDS)).as("@OnClose runs once").isNull();
    }

    // Pins WEB-HANDLER-SOCKET-20.
    @Test
    void aClientThatAnswersPingsStaysOpenForSeveralPeriodsWithNoApplicationMessage() throws Exception {
        AnsweringClient client = new AnsweringClient();
        WebSocket socket = HttpClient.newHttpClient().newWebSocketBuilder()
                .header("Authorization", "Bearer keep-alive-answering")
                .buildAsync(URI.create("ws://localhost:" + web.port() + "/keep-alive"), client)
                .get(20, TimeUnit.SECONDS);
        try {
            assertThat(client.messages.poll(20, TimeUnit.SECONDS)).contains("opened keep-alive-answering");

            assertThat(client.pings.await(30, TimeUnit.SECONDS))
                    .as("twelve pings, longer than a ping may stay unanswered")
                    .isTrue();

            assertThat(client.close).isNotDone();
            assertThat(client.messages).isEmpty();
            assertThat(KeepAliveSocket.ended("keep-alive-answering")).isEmpty();
        } finally {
            socket.abort();
        }
    }

    private void upgrade(java.net.@NotNull Socket tcp, @NotNull DataInputStream in, @NotNull String user)
            throws IOException {
        String request = String.join("\r\n", List.of(
                "GET /keep-alive HTTP/1.1",
                "Host: localhost:" + web.port(),
                "Upgrade: websocket",
                "Connection: Upgrade",
                "Sec-WebSocket-Version: 13",
                "Sec-WebSocket-Key: " + Base64.getEncoder().encodeToString(new byte[16]),
                "Authorization: Bearer " + user,
                "", ""));
        tcp.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
        tcp.getOutputStream().flush();
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        while (!head.toString(StandardCharsets.US_ASCII).endsWith("\r\n\r\n")) {
            int next = in.read();
            if (next < 0) {
                throw new EOFException("Connection ended during the handshake response.");
            }
            head.write(next);
        }
        assertThat(head.toString(StandardCharsets.US_ASCII)).startsWith("HTTP/1.1 101");
    }

    /** Reads one unfragmented, unmasked server frame. */
    private static @NotNull Frame readFrame(@NotNull DataInputStream in) throws IOException {
        int opcode = in.readUnsignedByte() & 0x0F;
        int length = in.readUnsignedByte() & 0x7F;
        if (length == 126) {
            length = in.readUnsignedShort();
        }
        byte[] payload = new byte[length];
        in.readFully(payload);
        return new Frame(opcode, payload);
    }

    private record Frame(int opcode, byte @NotNull [] payload) {

        int closeStatus() {
            return ByteBuffer.wrap(payload).getShort() & 0xFFFF;
        }
    }

    /** The JDK client answers a ping by itself; the listener only counts them. */
    private static final class AnsweringClient implements WebSocket.Listener {

        private final @NotNull BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        private final @NotNull CompletableFuture<Integer> close = new CompletableFuture<>();
        private final @NotNull CountDownLatch pings = new CountDownLatch(12);

        @Override
        public CompletionStage<?> onText(@NotNull WebSocket webSocket, @NotNull CharSequence data, boolean last) {
            messages.add(data.toString());
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onPing(@NotNull WebSocket webSocket, @NotNull ByteBuffer message) {
            pings.countDown();
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(@NotNull WebSocket webSocket, int statusCode, @NotNull String reason) {
            close.complete(statusCode);
            return null;
        }
    }
}
