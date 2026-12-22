package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * End-to-end oracle for the immediacy of {@link KekropWeb#stop()}: it does not wait for an in-flight response,
 * which the client then sees aborted, and it drops an open WebSocket connection without a close handshake
 * (the abnormal closure a client reports as status {@code 1006}: the connection ends with no {@code Close}
 * frame). Both tests carry a timeout, so a {@code stop()} that waited for the work to finish fails instead
 * of hanging.
 *
 * <p>Pins {@code WEB-CORE-SERVER-11}.
 */
@DisplayName("Stopping the server is immediate")
class ServerStopEndToEndTest {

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
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName(
            "a response still being written when stop() runs is aborted: the client never gets the whole body")
    void inFlightResponseIsAborted() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<InputStream> response =
                    client.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://localhost:"
                                                            + web.port()
                                                            + EndToEndRouteRegistrar
                                                                    .BIG_DOWNLOAD_PATH))
                                    .build(),
                            HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                assertThat(body.read()).isGreaterThanOrEqualTo(0);

                web.stop();

                // The body is half a gigabyte of unknown length: it can only end cleanly if the
                // server
                // finished writing it, so an end of the stream (or a failure) proves the abort.
                assertThatThrownBy(body::readAllBytes).isInstanceOf(IOException.class);
            }
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("an open WebSocket connection is dropped with no Close frame")
    void openSocketIsDroppedWithoutACloseHandshake() throws Exception {
        try (RawWebSocketClient client = RawWebSocketClient.connect(web.port(), "/echo/stop")) {
            RawWebSocketClient.Frame welcome = client.read();
            assertThat(welcome).isNotNull();

            web.stop();

            RawWebSocketClient.Frame next = nextFrameOrNullOnDrop(client);
            assertThat(next == null || next.opcode() != RawWebSocketClient.OPCODE_CLOSE)
                    .as(
                            "no Close frame must reach the client, but got status %s",
                            next == null ? "none" : next.closeStatus())
                    .isTrue();
        }
    }

    /** The next message, or {@code null} when the connection ended or was reset instead of delivering one. */
    private static RawWebSocketClient.Frame nextFrameOrNullOnDrop(
            @NotNull RawWebSocketClient client) {
        try {
            return client.read();
        } catch (IOException reset) {
            return null;
        }
    }
}
