package org.kekrop.it.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.server.KekropWeb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

/**
 * Task #743 / Issue #742: a real {@link SecuredInterceptor} rejection on a body-taking route
 * ({@code POST /secure/note}) is produced before the request body is read; the response must announce
 * {@code Connection: close}. The request is sent over a raw socket: headers with {@code Content-Length},
 * a fixed pause, then the body.
 */
class InterceptorRejectionConnectionCloseIT {

    private static final int ROUNDS = 5;
    private static final long PAUSE_MILLIS = 200;
    private static final String BODY = "{\"data\":\"hello\"}";

    private KekropWeb web;

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    @Test
    void anInterceptorRejectionBeforeTheBodyArrivesAnnouncesConnectionClose() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Observed observed = splitPostWithoutAuthorization();

            int roundNumber = round;
            assertSoftly(softly -> {
                softly.assertThat(observed.status()).as("round %d status", roundNumber).isEqualTo(401);
                softly.assertThat(observed.connectionHeader()).as("round %d Connection header", roundNumber)
                        .isEqualToIgnoringCase("close");
                softly.assertThat(observed.secondRequestFirstByte()).as("round %d second request on same socket", roundNumber)
                        .isEqualTo(-1);
            });
        }
    }

    private @NotNull Observed splitPostWithoutAuthorization() throws IOException, InterruptedException {
        try (Socket socket = new Socket("localhost", web.port())) {
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();
            byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
            out.write(("POST /secure/note HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n"
                    + "Content-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            Thread.sleep(PAUSE_MILLIS);
            writeQuietly(out, body);

            String statusLine = readLine(in);
            assertThat(statusLine).startsWith("HTTP/1.1 ");
            Map<String, String> headers = new HashMap<>();
            for (String line = readLine(in); !line.isEmpty(); line = readLine(in)) {
                int colon = line.indexOf(':');
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
            }
            String length = headers.get("content-length");
            if (length != null) {
                in.readNBytes(Integer.parseInt(length));
            }

            int first = -1;
            if (writeQuietly(out, "GET /secure/whoami HTTP/1.1\r\nHost: localhost\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII))) {
                try {
                    first = in.read();
                } catch (IOException e) {
                    first = -1;
                }
            }
            return new Observed(Integer.parseInt(statusLine.substring(9, 12)), headers.get("connection"), first);
        }
    }

    private static boolean writeQuietly(@NotNull OutputStream out, byte @NotNull [] bytes) {
        try {
            out.write(bytes);
            out.flush();
            return true;
        } catch (IOException e) {
            return false;
        }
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

    private record Observed(int status, @Nullable String connectionHeader, int secondRequestFirstByte) {
    }
}
