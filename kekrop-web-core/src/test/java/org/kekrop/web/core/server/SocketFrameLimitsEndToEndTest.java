package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * End-to-end oracle for the frame-level behaviour of the socket half that a handler cannot see: a binary
 * frame reaches no handler and leaves the connection usable, and a text message over Jetty's default
 * 65 536-byte limit closes the connection with status {@code 1009}. Frames are read and written raw, because
 * the status of a {@code Close} frame is not visible through the JDK client.
 *
 * <p>Pins {@code WEB-CORE-SOCKET-17}.
 */
@DisplayName("Socket frame handling on the wire")
class SocketFrameLimitsEndToEndTest {

    private static final int DEFAULT_MAX_TEXT_MESSAGE_BYTES = 65_536;
    private static final int STATUS_MESSAGE_TOO_BIG = 1009;

    private KekropWeb web;

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull RawWebSocketClient connectAndSkipWelcome(@NotNull String room)
            throws IOException {
        RawWebSocketClient client = connectedTo(room);
        RawWebSocketClient.Frame welcome = client.read();
        assertThat(welcome).isNotNull();
        assertThat(welcome.text()).isEqualTo("\"welcome:" + room + "\"");
        return client;
    }

    private @NotNull RawWebSocketClient connectedTo(@NotNull String room) throws IOException {
        return RawWebSocketClient.connect(web.port(), "/echo/" + room);
    }

    @Test
    @DisplayName(
            "a binary frame is ignored, the connection stays open and a later text frame is still delivered")
    void binaryFrameIsIgnoredAndTheConnectionStaysOpen() throws Exception {
        try (RawWebSocketClient client = connectAndSkipWelcome("binary")) {
            client.send(RawWebSocketClient.OPCODE_BINARY, new byte[] {1, 2, 3});
            client.sendText("after-binary");

            RawWebSocketClient.Frame reply = client.read();

            assertThat(reply).isNotNull();
            assertThat(reply.opcode()).isEqualTo(RawWebSocketClient.OPCODE_TEXT);
            assertThat(reply.text()).isEqualTo("\"echo:after-binary\"");
        }
    }

    @Test
    @DisplayName("a text message of exactly 65 536 bytes is delivered")
    void textMessageAtTheLimitIsDelivered() throws Exception {
        try (RawWebSocketClient client = connectAndSkipWelcome("at-limit")) {
            client.sendText("a".repeat(DEFAULT_MAX_TEXT_MESSAGE_BYTES));

            RawWebSocketClient.Frame reply = client.read();

            assertThat(reply).isNotNull();
            assertThat(reply.opcode()).isEqualTo(RawWebSocketClient.OPCODE_TEXT);
            assertThat(reply.text())
                    .isEqualTo("\"echo:" + "a".repeat(DEFAULT_MAX_TEXT_MESSAGE_BYTES) + "\"");
        }
    }

    @Test
    @DisplayName(
            "a text message over 65 536 bytes is not delivered and closes the connection with status 1009")
    void textMessageOverTheLimitClosesWithStatus1009() throws Exception {
        try (RawWebSocketClient client = connectAndSkipWelcome("over-limit")) {
            client.sendText("a".repeat(DEFAULT_MAX_TEXT_MESSAGE_BYTES + 1));

            RawWebSocketClient.Frame reply = client.read();

            assertThat(reply).isNotNull();
            assertThat(reply.opcode()).isEqualTo(RawWebSocketClient.OPCODE_CLOSE);
            assertThat(reply.closeStatus()).isEqualTo(STATUS_MESSAGE_TOO_BIG);
        }
    }
}
