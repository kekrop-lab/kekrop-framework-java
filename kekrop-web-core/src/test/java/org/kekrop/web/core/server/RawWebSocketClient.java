package org.kekrop.web.core.server;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A minimal RFC 6455 client over a plain {@link Socket}, for the tests that must see exactly what is on the
 * wire: the status of a {@code Close} frame, or that the connection ended with no {@code Close} frame at all
 * (the abnormal closure a higher-level client reports as status {@code 1006}). The JDK WebSocket client
 * hides both, and cannot send an arbitrary frame.
 *
 * <p>Single-threaded and blocking, with a read timeout so a test that never gets its frame fails instead of
 * hanging. It sends only masked, unfragmented frames and expects the server's frames to be unfragmented.
 */
final class RawWebSocketClient implements Closeable {

    static final int OPCODE_TEXT = 0x1;
    static final int OPCODE_BINARY = 0x2;
    static final int OPCODE_CLOSE = 0x8;
    static final int OPCODE_PING = 0x9;
    static final int OPCODE_PONG = 0xA;

    private static final int READ_TIMEOUT_MILLIS = 10_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * One received frame.
     *
     * @param opcode  the frame opcode
     * @param payload the unmasked payload
     */
    record Frame(int opcode, byte @NotNull [] payload) {

        /**
         * The status of a {@code Close} frame.
         *
         * @return the status code, or {@code -1} when the frame carries none
         */
        int closeStatus() {
            return payload.length < 2 ? -1 : ((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF);
        }

        @NotNull
        String text() {
            return new String(payload, StandardCharsets.UTF_8);
        }
    }

    private final @NotNull Socket socket;
    private final @NotNull DataInputStream in;
    private final @NotNull OutputStream out;

    private RawWebSocketClient(@NotNull Socket socket) throws IOException {
        this.socket = socket;
        this.in = new DataInputStream(socket.getInputStream());
        this.out = socket.getOutputStream();
    }

    /**
     * Opens a connection and completes the upgrade handshake.
     *
     * @param port the server port on the loopback interface
     * @param path the socket address to connect to
     * @return the connected client
     * @throws IOException when the connection fails or the server does not answer {@code 101}
     */
    static @NotNull RawWebSocketClient connect(int port, @NotNull String path) throws IOException {
        return connect(port, path, 0);
    }

    /**
     * Opens a connection with a given receive buffer, for a test whose client stops reading and needs the
     * server's writes to stall early.
     *
     * @param port               the server port on the loopback interface
     * @param path               the socket address to connect to
     * @param receiveBufferBytes the TCP receive buffer size, or {@code 0} for the system default
     * @return the connected client
     * @throws IOException when the connection fails or the server does not answer {@code 101}
     */
    static @NotNull RawWebSocketClient connect(
            int port, @NotNull String path, int receiveBufferBytes) throws IOException {
        Socket socket = new Socket();
        if (receiveBufferBytes > 0) {
            socket.setReceiveBufferSize(receiveBufferBytes);
        }
        socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
        socket.setSoTimeout(READ_TIMEOUT_MILLIS);
        RawWebSocketClient client = new RawWebSocketClient(socket);
        byte[] key = new byte[16];
        RANDOM.nextBytes(key);
        String request =
                "GET "
                        + path
                        + " HTTP/1.1\r\nHost: localhost:"
                        + port
                        + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: "
                        + Base64.getEncoder().encodeToString(key)
                        + "\r\n\r\n";
        client.out.write(request.getBytes(StandardCharsets.US_ASCII));
        client.out.flush();
        String statusLine = client.readHeaderBlock();
        if (!statusLine.startsWith("HTTP/1.1 101")) {
            socket.close();
            throw new IOException("Upgrade refused: " + statusLine);
        }
        return client;
    }

    private @NotNull String readHeaderBlock() throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        while (!head.toString(StandardCharsets.ISO_8859_1).endsWith("\r\n\r\n")) {
            int next = in.read();
            if (next < 0) {
                throw new EOFException("Connection ended during the handshake response.");
            }
            head.write(next);
        }
        String block = head.toString(StandardCharsets.US_ASCII);
        return block.substring(0, block.indexOf("\r\n"));
    }

    /**
     * Sends one masked, unfragmented frame.
     *
     * @param opcode  the frame opcode
     * @param payload the payload to send
     * @throws IOException when the write fails
     */
    void send(int opcode, byte @NotNull [] payload) throws IOException {
        ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 14);
        frame.write(0x80 | opcode);
        if (payload.length < 126) {
            frame.write(0x80 | payload.length);
        } else if (payload.length <= 0xFFFF) {
            frame.write(0x80 | 126);
            frame.write(payload.length >>> 8);
            frame.write(payload.length & 0xFF);
        } else {
            frame.write(0x80 | 127);
            for (int shift = 56; shift >= 0; shift -= 8) {
                frame.write((int) (((long) payload.length >>> shift) & 0xFF));
            }
        }
        byte[] mask = new byte[4];
        RANDOM.nextBytes(mask);
        frame.write(mask);
        byte[] masked = new byte[payload.length];
        for (int i = 0; i < payload.length; i++) {
            masked[i] = (byte) (payload[i] ^ mask[i % 4]);
        }
        frame.write(masked);
        out.write(frame.toByteArray());
        out.flush();
    }

    /**
     * Sends a text frame.
     *
     * @param text the text to send
     * @throws IOException when the write fails
     */
    void sendText(@NotNull String text) throws IOException {
        send(OPCODE_TEXT, text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Sends a {@code Close} frame: the closing handshake of the client, or its answer to the server's.
     *
     * @param status the close status
     * @throws IOException when the write fails
     */
    void sendClose(int status) throws IOException {
        send(OPCODE_CLOSE, new byte[] {(byte) (status >>> 8), (byte) status});
    }

    /**
     * Replaces the default read timeout.
     *
     * @param timeout the longest a single read may block
     * @throws IOException when the socket refuses the setting
     */
    void readTimeout(@NotNull Duration timeout) throws IOException {
        socket.setSoTimeout(Math.toIntExact(timeout.toMillis()));
    }

    /**
     * Reads the next message, reassembling a message the server fragmented into continuation frames.
     *
     * @return the message (a control frame as itself), or {@code null} when the server ended the connection
     *         with no further frame
     * @throws IOException when the read fails (including a connection reset or a read timeout)
     */
    @Nullable
    Frame read() throws IOException {
        int opcode = -1;
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        while (true) {
            RawFrame raw = readRawFrame();
            if (raw == null) {
                return null;
            }
            if (raw.opcode() != 0) {
                opcode = raw.opcode();
            }
            message.write(raw.payload());
            if (raw.fin()) {
                return new Frame(opcode, message.toByteArray());
            }
        }
    }

    private record RawFrame(boolean fin, int opcode, byte @NotNull [] payload) {}

    private @Nullable RawFrame readRawFrame() throws IOException {
        int first = in.read();
        if (first < 0) {
            return null;
        }
        int lengthByte = in.readUnsignedByte() & 0x7F;
        long length = lengthByte;
        if (lengthByte == 126) {
            length = in.readUnsignedShort();
        } else if (lengthByte == 127) {
            length = in.readLong();
        }
        byte[] payload = new byte[(int) length];
        in.readFully(payload);
        return new RawFrame((first & 0x80) != 0, first & 0x0F, payload);
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
