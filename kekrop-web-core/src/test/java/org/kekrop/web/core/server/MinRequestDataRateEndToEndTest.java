package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * The wire-level oracle for the minimum request body data rate (Task #836 / Issue #833), over a raw socket
 * against a real, started {@link KekropWeb} (WEB-CORE-TESTING-1).
 *
 * <p>The trickling client declares a 64 KiB body and then sends ONE byte every {@value #TRICKLE_INTERVAL_MILLIS}
 * ms, just inside the connector idle timeout of {@value #IDLE_TIMEOUT_SECONDS} s, so the idle timeout never
 * fires: only the minimum data rate can end such an exchange. Without it the exchange would last about
 * 64 Ki x 1.5 s (over 27 hours); the bound asserted here is {@value #CUT_OFF_BOUND_MILLIS} ms.
 *
 * <p>Pins {@code WEB-CORE-BODY-6}, {@code WEB-CORE-BODY-7}, {@code WEB-CORE-BODY-1}, {@code WEB-CORE-BODY-2},
 * {@code WEB-CORE-MULTIPART-3}, {@code WEB-CORE-MULTIPART-2}, {@code WEB-CORE-SERVER-8},
 * {@code WEB-CORE-PROBLEM-6}, {@code WEB-CORE-DISPATCH-4}, {@code WEB-CORE-DISPATCH-5}.
 */
class MinRequestDataRateEndToEndTest {

    private static final int IDLE_TIMEOUT_SECONDS = 2;

    /** Idle timeout minus a 500 ms margin: each trickled byte arrives before the idle timeout would fire. */
    private static final int TRICKLE_INTERVAL_MILLIS = 1_500;

    private static final int DECLARED_BODY_BYTES = 64 * 1024;

    /** Generous for the check (a handful of trickled bytes), tiny against the trickle's full duration. */
    private static final long CUT_OFF_BOUND_MILLIS = 9_000;

    /** How many trickled bytes the client is willing to send while waiting for the cut-off (about 12 s). */
    private static final int CUT_OFF_MAX_TRICKLES = 8;

    /** With the check disabled the trickling client must survive this many bytes (about 7.5 s, over 3 idle timeouts). */
    private static final int DISABLED_TRICKLES = 5;

    private static final String BOUNDARY = "kekropMinRateBoundary";
    private static final int PACED_CHUNK_BYTES = 4 * 1024;
    private static final int PACED_GAP_MILLIS = 150;

    private KekropWeb web;

    @AfterEach
    void stopServer() {
        if (web != null) {
            web.close();
        }
    }

    // Pins: WEB-CORE-BODY-6, WEB-CORE-BODY-1
    @Test
    void aTricklingClientOnABodyRouteIsCutOffWellBeforeItsBodyCouldComplete() throws Exception {
        web =
                KekropWeb.start(
                        config(
                                IDLE_TIMEOUT_SECONDS,
                                KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND));

        Trickle trickle =
                trickle(
                        EndToEndRouteRegistrar.ECHO_BODY_PATH,
                        "application/octet-stream",
                        new byte[0],
                        DECLARED_BODY_BYTES,
                        CUT_OFF_MAX_TRICKLES);

        assertCutOff(trickle);
    }

    // Pins: WEB-CORE-BODY-6, WEB-CORE-BODY-2, WEB-CORE-MULTIPART-3
    @Test
    void aTricklingClientOnAMultipartRouteIsCutOffWellBeforeItsBodyCouldComplete()
            throws Exception {
        web =
                KekropWeb.start(
                        config(
                                IDLE_TIMEOUT_SECONDS,
                                KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND));
        byte[] opening =
                ("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII);

        Trickle trickle =
                trickle(
                        EndToEndRouteRegistrar.UPLOAD_PATH,
                        "multipart/form-data; boundary=" + BOUNDARY,
                        opening,
                        DECLARED_BODY_BYTES,
                        CUT_OFF_MAX_TRICKLES);

        assertCutOff(trickle);
    }

    // Pins: WEB-CORE-BODY-6, WEB-CORE-PROBLEM-6
    @Test
    void theCutOffOfABodyRouteIsA408RequestTimeoutProblemWithConnectionClose() throws Exception {
        web =
                KekropWeb.start(
                        config(
                                IDLE_TIMEOUT_SECONDS,
                                KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND));

        Trickle trickle =
                trickle(
                        EndToEndRouteRegistrar.ECHO_BODY_PATH,
                        "application/octet-stream",
                        new byte[0],
                        DECLARED_BODY_BYTES,
                        CUT_OFF_MAX_TRICKLES);

        assertRequestTimeoutProblem(trickle);
    }

    // Pins: WEB-CORE-BODY-6, WEB-CORE-MULTIPART-2, WEB-CORE-PROBLEM-6
    @Test
    void theCutOffOfAMultipartRouteIsA408RequestTimeoutNotA400() throws Exception {
        web =
                KekropWeb.start(
                        config(
                                IDLE_TIMEOUT_SECONDS,
                                KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND));
        byte[] opening =
                ("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII);

        Trickle trickle =
                trickle(
                        EndToEndRouteRegistrar.UPLOAD_PATH,
                        "multipart/form-data; boundary=" + BOUNDARY,
                        opening,
                        DECLARED_BODY_BYTES,
                        CUT_OFF_MAX_TRICKLES);

        assertRequestTimeoutProblem(trickle);
    }

    // Pins: WEB-CORE-BODY-6, WEB-CORE-DISPATCH-4
    @Test
    void withTheRateCheckDisabledABodyReadHittingTheIdleTimeoutIsNotAnswered408RequestTimeout()
            throws Exception {
        web = KekropWeb.start(config(IDLE_TIMEOUT_SECONDS, 0));

        // Headers declaring a body, then silence: the body read ends at the connector idle timeout
        // (2 s), not at a rate check.
        Reply reply = silentClient(EndToEndRouteRegistrar.ECHO_BODY_PATH, 8_000);

        if (reply != null) {
            assertThat(reply.status())
                    .as("status of the answer to an idle-timeout body read with the rate check off")
                    .isNotEqualTo(408);
            assertThat(reply.body()).doesNotContain("REQUEST_TIMEOUT");
        }
    }

    // Pins: WEB-CORE-BODY-6, WEB-CORE-DISPATCH-4, WEB-CORE-DISPATCH-5
    @Test
    void aHandlersOwnIoExceptionCausedByATimeoutIsAn500NotA408() throws Exception {
        web =
                KekropWeb.start(
                        config(
                                IDLE_TIMEOUT_SECONDS,
                                KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND));

        for (String path :
                new String[] {
                    MinRateRouteRegistrar.DOWNSTREAM_TIMEOUT_PATH,
                    MinRateRouteRegistrar.DOWNSTREAM_TIMEOUT_UNCHECKED_PATH
                }) {
            java.net.http.HttpResponse<String> response;
            try (java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient()) {
                response =
                        client.send(
                                java.net.http.HttpRequest.newBuilder(
                                                java.net.URI.create(
                                                        "http://localhost:" + web.port() + path))
                                        .POST(java.net.http.HttpRequest.BodyPublishers.noBody())
                                        .build(),
                                java.net.http.HttpResponse.BodyHandlers.ofString());
            }

            assertThat(response.statusCode()).as("status for " + path).isEqualTo(500);
            assertThat(response.body())
                    .as("body for " + path)
                    .doesNotContain("REQUEST_TIMEOUT")
                    .contains("INTERNAL_ERROR");
        }
    }

    // Pins: WEB-CORE-BODY-6
    @Test
    void aRateViolationAfterTheResponseIsCommittedAbortsTheConnection() throws Exception {
        web =
                KekropWeb.start(
                        config(
                                IDLE_TIMEOUT_SECONDS,
                                KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND));

        // The handler commits a 200 and then keeps reading the trickled body; the client keeps
        // trickling and reading.
        Trickle trickle =
                trickle(
                        MinRateRouteRegistrar.COMMIT_THEN_READ_BODY_PATH,
                        "application/octet-stream",
                        new byte[0],
                        DECLARED_BODY_BYTES,
                        CUT_OFF_MAX_TRICKLES,
                        false);

        assertCutOff(trickle);
    }

    // Control. Pins: WEB-CORE-BODY-6
    @Test
    void aBodyReceivedAboveTheMinimumRateGetsTheOrdinaryResponse() throws Exception {
        web =
                KekropWeb.start(
                        config(
                                IDLE_TIMEOUT_SECONDS,
                                KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND));

        // 16 chunks of 4 KiB, one every 150 ms: about 27 KiB/s, far above 1 KiB/s, yet spread over
        // 2+ seconds.
        PacedResponse response = pacedPost(EndToEndRouteRegistrar.ECHO_BODY_PATH);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("\"length\":" + DECLARED_BODY_BYTES);
    }

    // Control. Pins: WEB-CORE-BODY-6
    @Test
    void aBodyReceivedInOneWriteIsUnaffected() throws Exception {
        web =
                KekropWeb.start(
                        config(
                                IDLE_TIMEOUT_SECONDS,
                                KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND));

        PacedResponse response =
                pacedPost(EndToEndRouteRegistrar.ECHO_BODY_PATH, DECLARED_BODY_BYTES, 0);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("\"length\":" + DECLARED_BODY_BYTES);
    }

    // Control. Pins: WEB-CORE-BODY-6
    @Test
    void withTheMinimumRateSetToZeroATricklingClientIsNotCutByTheCheck() throws Exception {
        web = KekropWeb.start(config(IDLE_TIMEOUT_SECONDS, 0));

        Trickle trickle =
                trickle(
                        EndToEndRouteRegistrar.ECHO_BODY_PATH,
                        "application/octet-stream",
                        new byte[0],
                        DECLARED_BODY_BYTES,
                        DISABLED_TRICKLES);

        assertThat(trickle.ended())
                .as(
                        "the exchange must still be open after %d trickled bytes (%d ms), but it ended after %d ms with status %s",
                        DISABLED_TRICKLES,
                        DISABLED_TRICKLES * TRICKLE_INTERVAL_MILLIS,
                        trickle.elapsedMillis(),
                        trickle.status())
                .isFalse();
        assertThat(trickle.bytesWritten()).isEqualTo(DISABLED_TRICKLES);
    }

    // Control. Pins: WEB-CORE-BODY-6, WEB-CORE-BODY-2
    @Test
    void withTheMinimumRateSetToZeroATricklingMultipartClientIsNotCutByTheCheck() throws Exception {
        web = KekropWeb.start(config(IDLE_TIMEOUT_SECONDS, 0));
        byte[] opening =
                ("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII);

        Trickle trickle =
                trickle(
                        EndToEndRouteRegistrar.UPLOAD_PATH,
                        "multipart/form-data; boundary=" + BOUNDARY,
                        opening,
                        DECLARED_BODY_BYTES,
                        DISABLED_TRICKLES);

        assertThat(trickle.ended())
                .as(
                        "the exchange must still be open after %d trickled bytes, but it ended after %d ms with status %s",
                        DISABLED_TRICKLES, trickle.elapsedMillis(), trickle.status())
                .isFalse();
    }

    private static void assertRequestTimeoutProblem(@NotNull Trickle trickle) {
        assertThat(trickle.reply())
                .as(
                        "the server must answer the cut-off with a 408 response, not only close the connection "
                                + "(ended after %d ms, %d trickled writes)",
                        trickle.elapsedMillis(), trickle.bytesWritten())
                .isNotNull();
        Reply reply = trickle.reply();
        assertThat(reply.status()).isEqualTo(408);
        assertThat(reply.headers().get("connection")).isEqualToIgnoringCase("close");
        assertThat(reply.headers().get("content-type")).startsWith("application/problem+json");
        assertThat(reply.body())
                .contains("\"status\":408")
                .contains("\"code\":\"REQUEST_TIMEOUT\"");
        assertThat(trickle.elapsedMillis())
                .as("time until the 408")
                .isLessThanOrEqualTo(CUT_OFF_BOUND_MILLIS);
    }

    private static void assertCutOff(@NotNull Trickle trickle) {
        assertThat(trickle.ended())
                .as(
                        "the server must end the exchange (408 or EOF/reset) within %d ms of a one-byte-per-%d-ms trickle; "
                                + "instead %d trickled writes succeeded over %d ms",
                        CUT_OFF_BOUND_MILLIS,
                        TRICKLE_INTERVAL_MILLIS,
                        trickle.bytesWritten(),
                        trickle.elapsedMillis())
                .isTrue();
        assertThat(trickle.elapsedMillis())
                .as("time until the server ended the exchange")
                .isLessThanOrEqualTo(CUT_OFF_BOUND_MILLIS);
    }

    /**
     * Sends the headers (declaring {@code declaredLength}) plus {@code preamble}, then up to {@code maxTrickles}
     * single bytes, one per {@value #TRICKLE_INTERVAL_MILLIS} ms. After each byte it waits that long for the
     * server: a response, an end of stream or a reset means the server ended the exchange; a read timeout means
     * it is still waiting for the body.
     */
    private @NotNull Trickle trickle(
            @NotNull String path,
            @NotNull String contentType,
            byte @NotNull [] preamble,
            int declaredLength,
            int maxTrickles)
            throws IOException, InterruptedException {
        return trickle(path, contentType, preamble, declaredLength, maxTrickles, true);
    }

    /**
     * As above; with {@code endOnReply} {@code false} a response the server sends does not end the loop (the
     * response is read and the client keeps trickling): only a closed or reset connection ends it.
     */
    private @NotNull Trickle trickle(
            @NotNull String path,
            @NotNull String contentType,
            byte @NotNull [] preamble,
            int declaredLength,
            int maxTrickles,
            boolean endOnReply)
            throws IOException, InterruptedException {
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(TRICKLE_INTERVAL_MILLIS);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();
            byte[] head = requestHead(path, contentType, declaredLength);
            byte[] first = Arrays.copyOf(head, head.length + preamble.length);
            System.arraycopy(preamble, 0, first, head.length, preamble.length);
            long start = System.nanoTime();
            out.write(first);
            out.flush();
            int written = 0;
            for (int i = 0; i < maxTrickles; i++) {
                try {
                    out.write('x');
                    out.flush();
                    written++;
                } catch (IOException e) {
                    return new Trickle(true, elapsedMillis(start), null, written);
                }
                try {
                    int b = in.read();
                    if (b == -1) {
                        return new Trickle(true, elapsedMillis(start), null, written);
                    }
                    if (!endOnReply) {
                        drain(in);
                        Thread.sleep(TRICKLE_INTERVAL_MILLIS);
                        continue;
                    }
                    return new Trickle(true, elapsedMillis(start), readReply(b, in), written);
                } catch (SocketTimeoutException stillWaitingForTheBody) {
                    // the server has not ended the exchange yet: next byte
                } catch (IOException reset) {
                    return new Trickle(true, elapsedMillis(start), null, written);
                }
            }
            return new Trickle(false, elapsedMillis(start), null, written);
        }
    }

    /** Sends headers declaring a body and nothing else, then waits up to {@code waitMillis} for an answer. */
    private @Nullable Reply silentClient(@NotNull String path, int waitMillis) throws IOException {
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(waitMillis);
            socket.getOutputStream()
                    .write(requestHead(path, "application/octet-stream", DECLARED_BODY_BYTES));
            socket.getOutputStream().flush();
            InputStream in = socket.getInputStream();
            try {
                int b = in.read();
                return b == -1 ? null : readReply(b, in);
            } catch (IOException noAnswerOrReset) {
                // SocketTimeoutException (no answer in time) and a reset both mean: no reply.
                return null;
            }
        }
    }

    private static void drain(@NotNull InputStream in) throws IOException {
        while (in.available() > 0) {
            in.readNBytes(in.available());
        }
    }

    /** Reads a whole response whose first byte {@code first} was already read. */
    private static @NotNull Reply readReply(int first, @NotNull InputStream in) throws IOException {
        Integer status = statusOf(first, in);
        java.util.Map<String, String> headers = new java.util.HashMap<>();
        for (String line = readLine(in); !line.isEmpty(); line = readLine(in)) {
            int colon = line.indexOf(':');
            headers.put(
                    line.substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT),
                    line.substring(colon + 1).trim());
        }
        String length = headers.get("content-length");
        String body =
                length == null
                        ? ""
                        : new String(
                                in.readNBytes(Integer.parseInt(length)), StandardCharsets.UTF_8);
        return new Reply(status == null ? -1 : status, headers, body);
    }

    private @NotNull PacedResponse pacedPost(@NotNull String path)
            throws IOException, InterruptedException {
        return pacedPost(path, PACED_CHUNK_BYTES, PACED_GAP_MILLIS);
    }

    /** Sends a {@code DECLARED_BODY_BYTES} body in chunks of {@code chunkBytes} with {@code gapMillis} between them. */
    private @NotNull PacedResponse pacedPost(@NotNull String path, int chunkBytes, int gapMillis)
            throws IOException, InterruptedException {
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(15_000);
            OutputStream out = socket.getOutputStream();
            out.write(requestHead(path, "application/octet-stream", DECLARED_BODY_BYTES));
            byte[] chunk = new byte[chunkBytes];
            Arrays.fill(chunk, (byte) 'x');
            for (int sent = 0; sent < DECLARED_BODY_BYTES; sent += chunkBytes) {
                out.write(chunk, 0, Math.min(chunkBytes, DECLARED_BODY_BYTES - sent));
                out.flush();
                if (gapMillis > 0) {
                    Thread.sleep(gapMillis);
                }
            }
            InputStream in = socket.getInputStream();
            Integer parsedStatus = statusOf(in.read(), in);
            int status = parsedStatus == null ? -1 : parsedStatus;
            int contentLength = -1;
            for (String line = readLine(in); !line.isEmpty(); line = readLine(in)) {
                if (line.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) {
                    contentLength = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
                }
            }
            String body =
                    contentLength < 0
                            ? ""
                            : new String(in.readNBytes(contentLength), StandardCharsets.UTF_8);
            return new PacedResponse(status, body);
        }
    }

    private static byte @NotNull [] requestHead(
            @NotNull String path, @NotNull String contentType, int declaredLength) {
        return ("POST "
                        + path
                        + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: "
                        + contentType
                        + "\r\nContent-Length: "
                        + declaredLength
                        + "\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII);
    }

    /** Reads the rest of the status line after its first byte {@code first} and returns the status code. */
    private static @Nullable Integer statusOf(int first, @NotNull InputStream in)
            throws IOException {
        if (first == -1) {
            throw new IOException("end of stream before a status line");
        }
        String line = (char) first + readLine(in);
        if (!line.startsWith("HTTP/1.1 ") || line.length() < 12) {
            return null;
        }
        return Integer.parseInt(line.substring(9, 12));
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

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    /** {@code ended}: the server answered, closed or reset; {@code status}: its status when it answered. */
    private record Trickle(
            boolean ended, long elapsedMillis, @Nullable Reply reply, int bytesWritten) {
        @Nullable
        Integer status() {
            return reply == null ? null : reply.status();
        }
    }

    private record Reply(
            int status, @NotNull java.util.Map<String, String> headers, @NotNull String body) {}

    private record PacedResponse(@Nullable Integer status, @NotNull String body) {}

    private static @NotNull KekropWebConfig config(
            int idleTimeoutSeconds, long minRequestDataRateBytesPerSecond) {
        return KekropWebConfig.builder()
                .port(0)
                .idleTimeoutSeconds(idleTimeoutSeconds)
                .minRequestDataRateBytesPerSecond(minRequestDataRateBytesPerSecond)
                .build();
    }
}
