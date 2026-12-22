package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.util.Callback;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.multipart.MultipartFormData;
import org.kekrop.web.core.multipart.MultipartParser;
import org.kekrop.web.core.route.HttpVerb;

/**
 * Oracle that {@link KekropWebRequest#contentType()} returns a {@code Content-Type} carrying a comma whole, and
 * that {@link MultipartParser#parse} (which the generated dispatcher feeds from it) reads the boundary out of it.
 *
 * <p>Pins {@code WEB-CORE-REQUEST-12}.
 */
@DisplayName("Content-Type with a comma")
class KekropWebRequestContentTypeTest {

    private Server server;
    private ServerConnector connector;
    private final AtomicReference<KekropWebRequest> captured = new AtomicReference<>();

    @BeforeEach
    void startJetty() throws Exception {
        server = new Server();
        connector = new ServerConnector(server);
        connector.setPort(0);
        server.addConnector(connector);
        server.setHandler(
                new Handler.Abstract() {
                    @Override
                    public boolean handle(Request request, Response response, Callback callback) {
                        captured.set(
                                new KekropWebRequest(
                                        HttpVerb.POST,
                                        "/",
                                        "/",
                                        Map.of(),
                                        RequestExtraction.queryParams(request),
                                        RequestExtraction.lowerCaseHeaders(request),
                                        RequestExtraction.cookies(request),
                                        InputStream.nullInputStream(),
                                        "127.0.0.1",
                                        config(),
                                        null));
                        callback.succeeded();
                        return true;
                    }
                });
        server.start();
    }

    @AfterEach
    void stopJetty() throws Exception {
        server.stop();
    }

    private @NotNull KekropWebRequest send(@NotNull String contentType) throws Exception {
        String raw =
                "POST / HTTP/1.1\r\nHost: localhost\r\nContent-Type: "
                        + contentType
                        + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
        try (Socket socket =
                new Socket(InetAddress.getLoopbackAddress(), connector.getLocalPort())) {
            socket.setSoTimeout(10_000);
            OutputStream out = socket.getOutputStream();
            out.write(raw.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            socket.getInputStream().readAllBytes();
        }
        KekropWebRequest request = captured.get();
        assertThat(request).as("the handler must have run").isNotNull();
        return request;
    }

    @Test
    @DisplayName(
            "contentType returns a quoted multipart boundary containing a comma whole, and the parser reads it")
    void quotedBoundaryWithCommaReachesTheParser() throws Exception {
        KekropWebRequest request = send("multipart/form-data; boundary=\"a,b\"");

        assertThat(request.contentType()).isEqualTo("multipart/form-data; boundary=\"a,b\"");

        String body = "--a,b\r\nContent-Disposition: form-data; name=\"f\"\r\n\r\nv\r\n--a,b--\r\n";
        MultipartFormData parsed =
                MultipartParser.parse(
                        request.contentType(),
                        new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII)),
                        config());
        assertThat(parsed.field("f")).isEqualTo("v");
    }

    private static @NotNull KekropWebConfig config() {
        return KekropWebConfig.builder().port(0).build();
    }
}
