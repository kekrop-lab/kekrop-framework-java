package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * The wire-level oracle for Task #837 (part of Issue #833): the request line and the whole header block
 * must arrive within a fixed deadline of the request's first byte, or the connection is closed. A client
 * trickling the head one byte just inside each idle-timeout window must not be able to hold the connection.
 *
 * <p>The production value is fixed at 20 seconds and has no configuration key. These tests shorten it through
 * the package-private seam this class ASSUMES the Coder provides:
 * <ul>
 *   <li>{@code static KekropWeb KekropWeb.start(KekropWebConfig, java.time.Duration requestHeadDeadline)} -
 *       the same as {@code start(KekropWebConfig)} with the head deadline replaced; and</li>
 *   <li>{@code static final java.time.Duration KekropWeb.REQUEST_HEAD_DEADLINE} - the production value,
 *       20 seconds, that {@code start(KekropWebConfig)} uses.</li>
 * </ul>
 *
 * <p>Pins {@code WEB-CORE-SERVER-12}, {@code WEB-CORE-SERVER-13}; controls pin {@code WEB-CORE-SERVER-8},
 * {@code WEB-CORE-SERVER-9}.
 */
class RequestHeadDeadlineEndToEndTest {

    private static final int IDLE_TIMEOUT_SECONDS = 2;
    private static final Duration SHORT_DEADLINE = Duration.ofSeconds(4);

    /** The slack granted past the deadline for the server to notice and close (timer granularity, scheduling). */
    private static final long CLOSE_MARGIN_MILLIS = 3_000;

    /** The trickle step: (idle timeout - 0.5 s), so every byte lands inside the idle-timeout window. */
    private static final int TRICKLE_STEP_MILLIS = 1_500;

    private static final int RESPONSE_TIMEOUT_MILLIS = 10_000;

    private KekropWeb web;

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    // Pins: WEB-CORE-SERVER-12, WEB-CORE-SERVER-13
    @Test
    void aHeadTrickledInsideEveryIdleTimeoutWindowIsClosedWithinTheDeadlinePlusMargin()
            throws Exception {
        web =
                KekropWeb.start(
                        config(IDLE_TIMEOUT_SECONDS, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES),
                        SHORT_DEADLINE);
        long limitMillis = SHORT_DEADLINE.toMillis() + CLOSE_MARGIN_MILLIS;

        long closedAfterMillis = -1;
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(TRICKLE_STEP_MILLIS);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();
            long start = System.nanoTime();
            out.write(
                    ("GET "
                                    + EndToEndRouteRegistrar.GREETING_PATH
                                    + " HTTP/1.1\r\nHost: localhost\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            // Every read below doubles as the pacing sleep: it times out after one trickle step.
            // Bytes the
            // server sends (a 408) are tolerated and read through to the close.
            while (elapsedMillis(start) <= limitMillis + TRICKLE_STEP_MILLIS) {
                try {
                    if (in.read() == -1) {
                        closedAfterMillis = elapsedMillis(start);
                        break;
                    }
                    continue;
                } catch (SocketTimeoutException stillOpen) {
                    // nothing from the server in this step: trickle one more header byte
                } catch (IOException reset) {
                    closedAfterMillis = elapsedMillis(start);
                    break;
                }
                try {
                    out.write('X');
                    out.flush();
                } catch (IOException broken) {
                    closedAfterMillis = elapsedMillis(start);
                    break;
                }
            }
        }

        assertThat(closedAfterMillis)
                .as(
                        "the server closes a connection whose head never completes, within %d ms of its first byte "
                                + "(-1 = still open after that: the head has no deadline)",
                        limitMillis)
                .isNotNegative()
                .isLessThanOrEqualTo(limitMillis);
    }

    // Pins: WEB-CORE-SERVER-12
    @Test
    void theProductionHeadDeadlineIsTwentySecondsFixed() {
        assertThat(KekropWeb.REQUEST_HEAD_DEADLINE).isEqualTo(Duration.ofSeconds(20));
    }

    // Pins: WEB-CORE-SERVER-12
    @Test
    void anOrdinaryRequestIsStillServed() throws Exception {
        web =
                KekropWeb.start(
                        config(IDLE_TIMEOUT_SECONDS, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES),
                        SHORT_DEADLINE);

        HttpResponse<String> response;
        try (HttpClient client = HttpClient.newHttpClient()) {
            response =
                    client.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://localhost:"
                                                            + web.port()
                                                            + EndToEndRouteRegistrar.GREETING_PATH))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
        }

        assertThat(response.statusCode()).isEqualTo(200);
    }

    // Pins: WEB-CORE-SERVER-12
    @Test
    void aHeadSentSlowlyButCompletedWithinTheDeadlineIsServed() throws Exception {
        web =
                KekropWeb.start(
                        config(IDLE_TIMEOUT_SECONDS, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES),
                        SHORT_DEADLINE);

        String status;
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(RESPONSE_TIMEOUT_MILLIS);
            OutputStream out = socket.getOutputStream();
            // About 2.4 s in six pieces: slow, inside the idle timeout at every step, inside the 4
            // s deadline.
            String[] pieces = {
                "GET " + EndToEndRouteRegistrar.GREETING_PATH + " HTTP/1.1\r\n",
                "Host: local",
                "host\r\n",
                "X-Slow: a",
                "b\r\n",
                "Connection: close\r\n\r\n"
            };
            for (String piece : pieces) {
                out.write(piece.getBytes(StandardCharsets.US_ASCII));
                out.flush();
                Thread.sleep(400);
            }
            status = statusLineOf(readHttpResponse(socket.getInputStream()));
        }

        assertThat(status).startsWith("HTTP/1.1 200");
    }

    // Pins: WEB-CORE-SERVER-12, WEB-CORE-SERVER-8
    @Test
    void anIdleKeepAliveConnectionIsNotClosedByTheHeadDeadlineBeforeTheIdleTimeout()
            throws Exception {
        // Deadline 2 s, idle timeout 6 s: after a served request the connection waits 3.5 s - past
        // the head
        // deadline, inside the idle timeout - and must still carry the next request.
        web =
                KekropWeb.start(
                        config(6, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES),
                        Duration.ofSeconds(2));
        byte[] request =
                ("GET "
                                + EndToEndRouteRegistrar.GREETING_PATH
                                + " HTTP/1.1\r\nHost: localhost\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII);

        String first;
        String second;
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(RESPONSE_TIMEOUT_MILLIS);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();
            out.write(request);
            out.flush();
            first = statusLineOf(readHttpResponse(in));
            Thread.sleep(3_500);
            out.write(request);
            out.flush();
            second = statusLineOf(readHttpResponse(in));
        }

        assertThat(first).startsWith("HTTP/1.1 200");
        assertThat(second).startsWith("HTTP/1.1 200");
    }

    // Pins: WEB-CORE-SERVER-9, WEB-CORE-SERVER-12
    @Test
    void anOversizedHeadStillGetsTheJetty431() throws Exception {
        web = KekropWeb.start(config(IDLE_TIMEOUT_SECONDS, 200), SHORT_DEADLINE);

        HttpResponse<String> response;
        try (HttpClient client = HttpClient.newHttpClient()) {
            response =
                    client.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://localhost:"
                                                            + web.port()
                                                            + EndToEndRouteRegistrar.GREETING_PATH))
                                    .header("X-Oversized", "x".repeat(4000))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
        }

        assertThat(response.statusCode()).isEqualTo(431);
    }

    // Pins: WEB-CORE-SERVER-12 (the deadline re-arms for every request of a keep-alive connection)
    @Test
    void aSecondRequestsHeadTrickledPastTheDeadlineOnAKeepAliveConnectionIsClosed()
            throws Exception {
        web =
                KekropWeb.start(
                        config(IDLE_TIMEOUT_SECONDS, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES),
                        SHORT_DEADLINE);
        long limitMillis = SHORT_DEADLINE.toMillis() + CLOSE_MARGIN_MILLIS;

        long closedAfterMillis;
        String first;
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(RESPONSE_TIMEOUT_MILLIS);
            OutputStream out = socket.getOutputStream();
            out.write(
                    ("GET "
                                    + EndToEndRouteRegistrar.GREETING_PATH
                                    + " HTTP/1.1\r\nHost: localhost\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            first = statusLineOf(readHttpResponse(socket.getInputStream()));

            long start = System.nanoTime();
            out.write(
                    ("GET "
                                    + EndToEndRouteRegistrar.GREETING_PATH
                                    + " HTTP/1.1\r\nHost: localhost\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            closedAfterMillis = trickleUntilClosed(socket, start, TRICKLE_STEP_MILLIS, limitMillis);
        }

        assertThat(first).startsWith("HTTP/1.1 200");
        assertThat(closedAfterMillis)
                .as(
                        "the second head, trickled, is closed within %d ms of its first byte (-1 = still open)",
                        limitMillis)
                .isNotNegative()
                .isLessThanOrEqualTo(limitMillis);
    }

    // Pins: WEB-CORE-SERVER-12 (the deadline is cancelled once the head is parsed)
    @Test
    void aHeadParsedInTimeIsNotClosedWhileItsHandlerRunsPastTheDeadline() throws Exception {
        web =
                KekropWeb.start(
                        config(6, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES),
                        Duration.ofSeconds(2));

        String status;
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(RESPONSE_TIMEOUT_MILLIS);
            socket.getOutputStream()
                    .write(
                            ("GET "
                                            + EndToEndRouteRegistrar.SLOW_PATH
                                            + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            status = statusLineOf(readHttpResponse(socket.getInputStream()));
        }

        assertThat(status).startsWith("HTTP/1.1 200");
    }

    // Pins: WEB-CORE-SERVER-12 (the deadline is cancelled once the head is parsed)
    @Test
    void aHeadParsedInTimeIsNotClosedWhileItsBodyIsReadPastTheDeadline() throws Exception {
        web =
                KekropWeb.start(
                        config(6, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES),
                        Duration.ofSeconds(2));

        String status;
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(RESPONSE_TIMEOUT_MILLIS);
            OutputStream out = socket.getOutputStream();
            out.write(
                    ("POST "
                                    + EndToEndRouteRegistrar.ECHO_BODY_PATH
                                    + " HTTP/1.1\r\nHost: localhost\r\n"
                                    + "Content-Type: application/octet-stream\r\nContent-Length: 4\r\nConnection: close\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            // Four seconds of body, one byte a second: twice the 2 s deadline, inside the 6 s idle
            // timeout.
            for (int i = 0; i < 4; i++) {
                Thread.sleep(1_000);
                out.write('b');
                out.flush();
            }
            status = statusLineOf(readHttpResponse(socket.getInputStream()));
        }

        assertThat(status).startsWith("HTTP/1.1 200");
    }

    // Pins: WEB-CORE-SERVER-12 (an upgraded connection is not an HTTP head)
    @Test
    void aWebSocketUpgradeIsNotClosedByTheHeadDeadlineAfterwards() throws Exception {
        web =
                KekropWeb.start(
                        config(6, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES),
                        Duration.ofSeconds(2));

        RawWebSocketClient.Frame welcome;
        RawWebSocketClient.Frame echo;
        try (RawWebSocketClient client = RawWebSocketClient.connect(web.port(), "/echo/deadline")) {
            welcome = client.read();
            // Past the 2 s deadline, inside the 6 s idle timeout, then a frame: the connection must
            // still work.
            Thread.sleep(3_500);
            client.sendText("ping");
            echo = client.read();
        }

        assertThat(welcome).isNotNull();
        assertThat(echo).isNotNull();
        assertThat(echo.text()).contains("echo:ping");
    }

    // Pins: WEB-CORE-SERVER-12, WEB-CORE-SERVER-8 (no first byte, no head deadline: the idle
    // timeout governs)
    @Test
    void aFreshConnectionSilentPastTheDeadlineButInsideTheIdleTimeoutStillServesARequest()
            throws Exception {
        // Deadline 2 s, idle timeout 6 s: 3.5 s of silence is past the deadline and well inside the
        // idle timeout.
        web =
                KekropWeb.start(
                        config(6, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES),
                        Duration.ofSeconds(2));

        String status;
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(RESPONSE_TIMEOUT_MILLIS);
            Thread.sleep(3_500);
            OutputStream out = socket.getOutputStream();
            out.write(
                    ("GET "
                                    + EndToEndRouteRegistrar.GREETING_PATH
                                    + " HTTP/1.1\r\nHost: localhost\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            status = statusLineOf(readHttpResponse(socket.getInputStream()));
        }

        assertThat(status).startsWith("HTTP/1.1 200");
    }

    // Pins: WEB-CORE-SERVER-12 (the clock starts at the request's FIRST byte, also when it arrived
    // pipelined)
    @Test
    void aPipelinedSecondHeadTrickledAfterTheFirstRequestIsClosedWithinTheDeadlineOfItsFirstByte()
            throws Exception {
        // Deadline 2 s, idle timeout 6 s, trickle step 2.5 s: closed by the deadline from the
        // second head's
        // first byte (t = 0) at about 2 s; a clock started only at the first LATER read closes at
        // about 4.5 s.
        web =
                KekropWeb.start(
                        config(6, KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES),
                        Duration.ofSeconds(2));
        long limitMillis = 3_000;
        byte[] pipelined =
                ("GET "
                                + EndToEndRouteRegistrar.GREETING_PATH
                                + " HTTP/1.1\r\nHost: localhost\r\n\r\n"
                                + "GET "
                                + EndToEndRouteRegistrar.GREETING_PATH
                                + " HTTP/1.1\r\nHost: localhost\r\n")
                        .getBytes(StandardCharsets.US_ASCII);

        long closedAfterMillis;
        try (Socket socket = new Socket("localhost", web.port())) {
            OutputStream out = socket.getOutputStream();
            long start = System.nanoTime();
            out.write(pipelined);
            out.flush();
            closedAfterMillis = trickleUntilClosed(socket, start, 2_500, limitMillis);
        }

        assertThat(closedAfterMillis)
                .as(
                        "the pipelined second head is closed within %d ms of its first byte (-1 = still open)",
                        limitMillis)
                .isNotNegative()
                .isLessThanOrEqualTo(limitMillis);
    }

    /**
     * Trickles one header byte every {@code stepMillis} (each read doubles as the pacing sleep) until the server
     * closes the connection or {@code limitMillis} plus one step have passed. Bytes the server sends are read
     * through to the close.
     *
     * @return the milliseconds since {@code startNanos} at which the close was seen, or {@code -1} when still open
     */
    private static long trickleUntilClosed(
            @NotNull Socket socket, long startNanos, int stepMillis, long limitMillis)
            throws IOException {
        socket.setSoTimeout(stepMillis);
        OutputStream out = socket.getOutputStream();
        InputStream in = socket.getInputStream();
        while (elapsedMillis(startNanos) <= limitMillis + stepMillis) {
            try {
                if (in.read() == -1) {
                    return elapsedMillis(startNanos);
                }
                continue;
            } catch (SocketTimeoutException stillOpen) {
                // nothing from the server in this step: trickle one more header byte
            } catch (IOException reset) {
                return elapsedMillis(startNanos);
            }
            try {
                out.write('X');
                out.flush();
            } catch (IOException broken) {
                return elapsedMillis(startNanos);
            }
        }
        return -1;
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    /** Reads one complete HTTP/1.1 response (Content-Length or chunked body) and returns it as text. */
    private static @NotNull String readHttpResponse(@NotNull InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        while (doesNotEndWith(head, "\r\n\r\n")) {
            int b = in.read();
            if (b == -1) {
                return head.toString(StandardCharsets.ISO_8859_1);
            }
            head.write(b);
        }
        String headText = head.toString(StandardCharsets.ISO_8859_1);
        String lower = headText.toLowerCase(Locale.ROOT);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        int marker = lower.indexOf("content-length:");
        if (marker >= 0) {
            int lineEnd = lower.indexOf("\r\n", marker);
            int length =
                    Integer.parseInt(
                            lower.substring(marker + "content-length:".length(), lineEnd).trim());
            for (int i = 0; i < length; i++) {
                body.write(in.read());
            }
        } else if (lower.contains("transfer-encoding: chunked")) {
            while (doesNotEndWith(body, "0\r\n\r\n")) {
                int b = in.read();
                if (b == -1) {
                    break;
                }
                body.write(b);
            }
        }
        return headText + body.toString(StandardCharsets.ISO_8859_1);
    }

    private static boolean doesNotEndWith(
            @NotNull ByteArrayOutputStream buffer, @NotNull String suffix) {
        byte[] bytes = buffer.toByteArray();
        byte[] tail = suffix.getBytes(StandardCharsets.US_ASCII);
        if (bytes.length < tail.length) {
            return true;
        }
        for (int i = 0; i < tail.length; i++) {
            if (bytes[bytes.length - tail.length + i] != tail[i]) {
                return true;
            }
        }
        return false;
    }

    private static @NotNull String statusLineOf(@NotNull String response) {
        int end = response.indexOf("\r\n");
        return end < 0 ? response : response.substring(0, end);
    }

    private static @NotNull KekropWebConfig config(int idleTimeoutSeconds, int maxHeaderSizeBytes) {
        return KekropWebConfig.builder()
                .port(0)
                .idleTimeoutSeconds(idleTimeoutSeconds)
                .maxHeaderSizeBytes(maxHeaderSizeBytes)
                .minRequestDataRateBytesPerSecond(
                        0L /* minimum body rate off: this suite pins the head deadline, and one test trickles a body at 1 byte/s */)
                .build();
    }
}
