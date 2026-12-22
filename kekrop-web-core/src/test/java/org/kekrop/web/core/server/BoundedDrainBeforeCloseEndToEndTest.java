package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * The wire-level oracle for Task #830 / Issue #829: a {@code Connection: close} response sent while a large
 * request body is still unread must reach the client, not be lost to a TCP reset. The request is sent over a
 * raw socket as headers plus the whole body in ONE write, many rounds over fresh connections.
 */
class BoundedDrainBeforeCloseEndToEndTest {

    private static final long LIMIT_BYTES = 64 * 1024;
    private static final int OVER_LIMIT_BYTES = 512 * 1024;
    private static final int ROUNDS = 60;
    private static final int SOCKET_TIMEOUT_MILLIS = 10_000;
    private static final int SILENCE_MILLIS = 3_000;
    private static final int PROBES = 5;
    private static final int PROBE_GAP_MILLIS = 200;

    private static final int TRICKLE_IDLE_TIMEOUT_SECONDS = 2;
    private static final Duration TRICKLE_DRAIN_DEADLINE = Duration.ofSeconds(3);
    private static final long TRICKLE_INTERVAL_MILLIS = 1_500;
    private static final long TRICKLE_MARGIN_MILLIS = 5_000;
    private static final int TRICKLE_FIRST_CHUNK_BYTES = 128 * 1024;
    private static final int TRICKLE_REMAINDER_BYTES = 1024 * 1024;

    private KekropWeb web;

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    // Pins: WEB-CORE-DISPATCH-17
    @Test
    void aBodyLimit413ForAHugeUnreadRemainderIsDeliveredCompleteInEveryRound() throws Exception {
        web = KekropWeb.start(config(LIMIT_BYTES, KekropWebConfig.DEFAULT_IDLE_TIMEOUT_SECONDS));

        List<String> losses = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            try {
                Response response =
                        oneWritePost(
                                EndToEndRouteRegistrar.ECHO_BODY_PATH,
                                (int) LIMIT_BYTES + OVER_LIMIT_BYTES);
                if (response.status() != 413
                        || !"close".equalsIgnoreCase(response.headers().get("connection"))) {
                    losses.add(
                            "round "
                                    + round
                                    + ": status "
                                    + response.status()
                                    + ", headers "
                                    + response.headers());
                }
            } catch (IOException e) {
                losses.add("round " + round + ": " + e);
            }
        }

        assertThat(losses)
                .as("rounds that did not read a complete 413 with Connection: close, of %d", ROUNDS)
                .isEmpty();
    }

    // Pins: WEB-CORE-DISPATCH-17
    @Test
    void theDrainStopsAtTheTwoMiBBoundAndClosesWithoutWaitingForTheRestOrTheIdleTimeout()
            throws Exception {
        web = KekropWeb.start(config(LIMIT_BYTES, KekropWebConfig.DEFAULT_IDLE_TIMEOUT_SECONDS));

        // 2.5 MiB of a declared 4 MiB, then silence: only the bound can end the drain well before
        // the 30 s idle timeout.
        assertThat(serverClosedAfterSilence(4 * 1024 * 1024, 2 * 1024 * 1024 + 512 * 1024))
                .as("the server closed the connection after the 2 MiB bound")
                .isTrue();
    }

    // Pins: WEB-CORE-DISPATCH-17
    @Test
    void theDrainEndsAtTheIdleTimeoutWhenTheClientGoesSilent() throws Exception {
        web = KekropWeb.start(config(LIMIT_BYTES, 1));

        assertThat(serverClosedAfterSilence(1024 * 1024, 100 * 1024))
                .as("the server closed the connection after the 1 s idle timeout")
                .isTrue();
    }

    /**
     * Task #835: a client trickling one byte just inside each idle-timeout window must not keep the drain alive
     * past the total deadline. The server is started through the package-private
     * {@code KekropWeb.startWithDrainDeadline(KekropWebConfig, Duration)}, exactly like
     * {@code KekropWeb.start(KekropWebConfig)} but with the drain's total deadline shortened to the given value.
     * The server half-closes right after the 413, so the close is detected by write probes: a write to a fully
     * closed connection fails (reset) within two probes.
     */
    // Pins: WEB-CORE-DISPATCH-17
    @Test
    void aTricklingClientCannotKeepTheDrainAliveBeyondTheTotalDeadline() throws Exception {
        web =
                KekropWeb.startWithDrainDeadline(
                        config(LIMIT_BYTES, TRICKLE_IDLE_TIMEOUT_SECONDS), TRICKLE_DRAIN_DEADLINE);

        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(SOCKET_TIMEOUT_MILLIS);
            int declared = (int) LIMIT_BYTES + TRICKLE_REMAINDER_BYTES;
            byte[] head =
                    ("POST "
                                    + EndToEndRouteRegistrar.ECHO_BODY_PATH
                                    + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/octet-stream\r\n"
                                    + "Content-Length: "
                                    + declared
                                    + "\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII);
            byte[] first =
                    Arrays.copyOf(
                            head, head.length + (int) LIMIT_BYTES + TRICKLE_FIRST_CHUNK_BYTES);
            Arrays.fill(first, head.length, first.length, (byte) 'x');
            OutputStream out = socket.getOutputStream();
            out.write(first);
            out.flush();

            Response response = readResponse(socket.getInputStream());
            assertThat(response.status()).as("status").isEqualTo(413);
            assertThat(response.headers().get("connection"))
                    .as("Connection header")
                    .isEqualToIgnoringCase("close");

            long start = System.nanoTime();
            long limitMillis = TRICKLE_DRAIN_DEADLINE.toMillis() + TRICKLE_MARGIN_MILLIS;
            long closedAfterMillis;
            // One probe byte per interval from a scheduler thread; the first failed write completes
            // the future.
            CompletableFuture<Long> closed = new CompletableFuture<>();
            // try-with-resources owns the executor; shutdownNow() in the finally keeps the
            // immediate-stop semantics
            // (close() alone would wait for the running probe instead of interrupting it).
            try (ScheduledExecutorService prober = Executors.newSingleThreadScheduledExecutor()) {
                try {
                    prober.scheduleWithFixedDelay(
                            () -> {
                                try {
                                    out.write('x');
                                    out.flush();
                                } catch (IOException e) {
                                    closed.complete((System.nanoTime() - start) / 1_000_000);
                                }
                            },
                            TRICKLE_INTERVAL_MILLIS,
                            TRICKLE_INTERVAL_MILLIS,
                            TimeUnit.MILLISECONDS);
                    closedAfterMillis =
                            closed.get(
                                    limitMillis + TRICKLE_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
                } catch (TimeoutException stillOpen) {
                    closedAfterMillis = -1;
                } finally {
                    prober.shutdownNow();
                }
            }

            assertThat(closedAfterMillis)
                    .as(
                            "millis after the 413 until the server closed the connection (-1: still open), deadline %d ms + margin %d ms",
                            TRICKLE_DRAIN_DEADLINE.toMillis(), TRICKLE_MARGIN_MILLIS)
                    .isBetween(0L, limitMillis);
        }
    }

    /**
     * Sends headers declaring {@code declaredLength} plus {@code sentBody} body bytes, then stays silent for
     * {@code SILENCE_MILLIS}. The response ends with a FIN as soon as it is written (Jetty half-closes), so the
     * client cannot see the server's real close that way; instead it probes by writing afterwards: a write to a
     * connection the server has fully closed fails (reset) within a few probes, one to a server still draining
     * succeeds. Returns whether a probe failed.
     */
    private boolean serverClosedAfterSilence(int declaredLength, int sentBody) throws Exception {
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(SOCKET_TIMEOUT_MILLIS);
            byte[] head =
                    ("POST "
                                    + EndToEndRouteRegistrar.ECHO_BODY_PATH
                                    + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/octet-stream\r\n"
                                    + "Content-Length: "
                                    + declaredLength
                                    + "\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII);
            byte[] request = Arrays.copyOf(head, head.length + sentBody);
            Arrays.fill(request, head.length, request.length, (byte) 'x');
            OutputStream out = socket.getOutputStream();
            try {
                out.write(request);
                out.flush();
            } catch (IOException e) {
                // the server already closed (the bound was reached while the body was still being
                // sent)
                return true;
            }
            Thread.sleep(SILENCE_MILLIS);
            for (int probe = 0; probe < PROBES; probe++) {
                try {
                    out.write('x');
                    out.flush();
                } catch (IOException e) {
                    return true;
                }
                Thread.sleep(PROBE_GAP_MILLIS);
            }
            return false;
        }
    }

    private @NotNull Response oneWritePost(@NotNull String path, int bodyLength)
            throws IOException {
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(SOCKET_TIMEOUT_MILLIS);
            byte[] head =
                    ("POST "
                                    + path
                                    + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/octet-stream\r\n"
                                    + "Content-Length: "
                                    + bodyLength
                                    + "\r\n\r\n")
                            .getBytes(StandardCharsets.US_ASCII);
            byte[] request = Arrays.copyOf(head, head.length + bodyLength);
            Arrays.fill(request, head.length, request.length, (byte) 'x');
            OutputStream out = socket.getOutputStream();
            out.write(request);
            out.flush();
            return readResponse(socket.getInputStream());
        }
    }

    private static @NotNull Response readResponse(@NotNull InputStream in) throws IOException {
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
            int expected = Integer.parseInt(length);
            if (in.readNBytes(expected).length != expected) {
                throw new IOException("response body cut short");
            }
        }
        return new Response(status, headers);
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

    private record Response(int status, @NotNull Map<String, String> headers) {}

    private static @NotNull KekropWebConfig config(long maxBodySizeBytes, int idleTimeoutSeconds) {
        return KekropWebConfig.builder()
                .port(0)
                .maxBodySizeBytes(maxBodySizeBytes)
                .idleTimeoutSeconds(idleTimeoutSeconds)
                .build();
    }
}
