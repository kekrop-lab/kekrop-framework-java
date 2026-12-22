package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * The wire-level oracle for Task #743 / Issue #742: a response completed while the request body is not
 * fully read (a refusal before the route reads its body, or the pre-read {@code 413}) must announce
 * {@code Connection: close}, because the server then closes the connection. A request whose body was
 * fully read keeps the connection persistent. The request is sent over a raw socket: headers with
 * {@code Content-Length} first, a fixed pause, then the body - so the refusal is produced while the body
 * has not yet arrived.
 *
 * <p>Pins {@code WEB-CORE-BODY-1}, {@code WEB-CORE-DISPATCH-9}, {@code WEB-CORE-DISPATCH-14}.
 */
class UnreadRequestBodyConnectionCloseEndToEndTest {

    private static final long TINY_CAP_BYTES = 10;
    private static final int ROUNDS = 5;
    private static final long PAUSE_MILLIS = 200;
    private static final int SOCKET_TIMEOUT_MILLIS = 5000;

    private KekropWeb web;

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    @Test
    void aRefusalBeforeTheBodyIsReadAnnouncesConnectionCloseAndTheConnectionIsNotReusable()
            throws Exception {
        web = KekropWeb.start(configWithMaxBodySize(KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES));

        for (int round = 0; round < ROUNDS; round++) {
            RoundResult result = splitPost(EndToEndRouteRegistrar.REJECT_UNREAD_BODY_PATH, 20);

            int roundNumber = round;
            assertSoftly(softly -> {
                softly.assertThat(result.response().status())
                        .as("round %d status", roundNumber)
                        .isEqualTo(401);
                softly.assertThat(result.response().header("connection"))
                        .as("round %d Connection header", roundNumber)
                        .isEqualToIgnoringCase("close");
                softly.assertThat(result.secondRequestFirstByte())
                        .as("round %d second request on same socket", roundNumber)
                        .isEqualTo(-1);
            });
        }
    }

    @Test
    void aPreReadBodyLimitRefusalAnnouncesConnectionCloseAndTheConnectionIsNotReusable()
            throws Exception {
        web = KekropWeb.start(configWithMaxBodySize(TINY_CAP_BYTES));

        for (int round = 0; round < ROUNDS; round++) {
            RoundResult result =
                    splitPost(EndToEndRouteRegistrar.ECHO_BODY_PATH, (int) TINY_CAP_BYTES + 1);

            int roundNumber = round;
            assertSoftly(softly -> {
                softly.assertThat(result.response().status())
                        .as("round %d status", roundNumber)
                        .isEqualTo(413);
                softly.assertThat(result.response().header("connection"))
                        .as("round %d Connection header", roundNumber)
                        .isEqualToIgnoringCase("close");
                softly.assertThat(result.secondRequestFirstByte())
                        .as("round %d second request on same socket", roundNumber)
                        .isEqualTo(-1);
            });
        }
    }

    @Test
    void controlARouteThatReadsTheBodyAnswers204KeepsTheConnectionAndServesASecondRequest()
            throws Exception {
        web = KekropWeb.start(configWithMaxBodySize(KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES));

        for (int round = 0; round < ROUNDS; round++) {
            RoundResult result = splitPost(EndToEndRouteRegistrar.READ_BODY_NO_CONTENT_PATH, 20);

            int roundNumber = round;
            assertSoftly(softly -> {
                softly.assertThat(result.response().status())
                        .as("round %d status", roundNumber)
                        .isEqualTo(204);
                softly.assertThat(result.response().header("connection"))
                        .as("round %d Connection header", roundNumber)
                        .isNull();
                softly.assertThat(result.secondRequestStatus())
                        .as("round %d second request status", roundNumber)
                        .isEqualTo(200);
            });
        }
    }

    /**
     * Sends a POST whose headers declare {@code bodyLength}, pauses, sends the body, reads the response,
     * then writes a second request on the same socket and reads its first byte.
     */
    private @NotNull RoundResult splitPost(@NotNull String path, int bodyLength)
            throws IOException, InterruptedException {
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(SOCKET_TIMEOUT_MILLIS);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();
            out.write(
                    ("POST "
                                    + path
                                    + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/octet-stream\r\n"
                                    + "Content-Length: "
                                    + bodyLength
                                    + "\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            Thread.sleep(PAUSE_MILLIS);
            byte[] body = new byte[bodyLength];
            Arrays.fill(body, (byte) 'x');
            writeQuietly(out, body);

            RawResponse response = readResponse(in);

            boolean written =
                    writeQuietly(
                            out,
                            ("GET "
                                            + EndToEndRouteRegistrar.GREETING_PATH
                                            + " HTTP/1.1\r\nHost: localhost\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
            int first = -1;
            int status = -1;
            if (written) {
                try {
                    first = in.read();
                    if (first != -1) {
                        status =
                                readResponse(
                                                new SequenceInputStream(
                                                        new ByteArrayInputStream(
                                                                new byte[] {(byte) first}),
                                                        in))
                                        .status();
                    }
                } catch (IOException e) {
                    first = -1;
                }
            }
            return new RoundResult(response, first, status);
        }
    }

    /** A write to a connection the server already closed may fail; that is an observation, not an error. */
    private static boolean writeQuietly(@NotNull OutputStream out, byte @NotNull [] bytes) {
        try {
            out.write(bytes);
            out.flush();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static @NotNull RawResponse readResponse(@NotNull InputStream in) throws IOException {
        String statusLine = readLine(in);
        assertThat(statusLine).as("status line").startsWith("HTTP/1.1 ");
        int status = Integer.parseInt(statusLine.substring(9, 12));
        Map<String, String> headers = new HashMap<>();
        for (String line = readLine(in); !line.isEmpty(); line = readLine(in)) {
            int colon = line.indexOf(':');
            headers.put(
                    line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                    line.substring(colon + 1).trim());
        }
        String length = headers.get("content-length");
        if (length != null) {
            in.readNBytes(Integer.parseInt(length));
        }
        return new RawResponse(status, headers);
    }

    private static @NotNull String readLine(@NotNull InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        for (int b = in.read(); b != '\n'; b = in.read()) {
            if (b == -1) {
                throw new IOException("end of stream before a full line: " + line);
            }
            if (b != '\r') {
                line.write(b);
            }
        }
        return line.toString(StandardCharsets.US_ASCII);
    }

    private record RawResponse(int status, @NotNull Map<String, String> headers) {

        @Nullable
        String header(@NotNull String lowerCaseName) {
            return headers.get(lowerCaseName);
        }
    }

    private record RoundResult(
            @NotNull RawResponse response, int secondRequestFirstByte, int secondRequestStatus) {}

    private static @NotNull KekropWebConfig configWithMaxBodySize(long maxBodySizeBytes) {
        return KekropWebConfig.builder().port(0).maxBodySizeBytes(maxBodySizeBytes).build();
    }
}
