package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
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

/**
 * Oracle for the three extraction maps {@link RequestExtraction} builds off a live Jetty request: header names
 * lower-cased with every instance of a repeated header collected in arrival order, query parameters keyed by
 * name with every value in arrival order, a repeated cookie name keeping its last value, and all three maps
 * (and the lists inside them) immutable. A bare Jetty server with a capturing handler stands in for the
 * dispatcher, and the request is sent as raw bytes so the repeated headers reach the server exactly as written.
 *
 * <p>Pins {@code WEB-CORE-REQUEST-12}.
 */
@DisplayName("Request extraction rules")
class RequestExtractionTest {

    private record Extracted(
            @NotNull Map<String, List<String>> queryParams,
            @NotNull Map<String, List<String>> headers,
            @NotNull Map<String, String> cookies) {}

    private Server server;
    private ServerConnector connector;
    private final AtomicReference<Extracted> captured = new AtomicReference<>();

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
                                new Extracted(
                                        RequestExtraction.queryParams(request),
                                        RequestExtraction.lowerCaseHeaders(request),
                                        RequestExtraction.cookies(request)));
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

    private @NotNull Extracted extract(
            @NotNull String requestTarget, @NotNull String... headerLines) throws Exception {
        StringBuilder raw =
                new StringBuilder("GET " + requestTarget + " HTTP/1.1\r\nHost: localhost\r\n");
        for (String header : headerLines) {
            raw.append(header).append("\r\n");
        }
        raw.append("Connection: close\r\n\r\n");
        try (Socket socket =
                new Socket(InetAddress.getLoopbackAddress(), connector.getLocalPort())) {
            socket.setSoTimeout(10_000);
            OutputStream out = socket.getOutputStream();
            out.write(raw.toString().getBytes(StandardCharsets.US_ASCII));
            out.flush();
            // The handler has run once the response (or the end of the stream) arrives.
            socket.getInputStream().readAllBytes();
        }
        Extracted extracted = captured.get();
        assertThat(extracted).as("the handler must have run").isNotNull();
        return extracted;
    }

    @Test
    @DisplayName(
            "header names are lower-cased and every instance of a repeated header is collected in order")
    void headersAreLowerCasedAndMultiValued() throws Exception {
        Extracted extracted = extract("/", "X-Multi: first", "x-MULTI: second", "X-Single: only");

        assertThat(extracted.headers().get("x-multi")).containsExactly("first", "second");
        assertThat(extracted.headers().get("x-single")).containsExactly("only");
        assertThat(extracted.headers()).doesNotContainKeys("X-Multi", "x-MULTI", "X-Single");
    }

    @Test
    @DisplayName("query parameters map each name to all its values in arrival order")
    void queryParametersCollectEveryValueInOrder() throws Exception {
        Extracted extracted = extract("/?k=1&other=x&k=2&k=3");

        assertThat(extracted.queryParams().get("k")).containsExactly("1", "2", "3");
        assertThat(extracted.queryParams().get("other")).containsExactly("x");
    }

    @Test
    @DisplayName(
            "a repeated cookie name keeps its last value, within one Cookie header and across several")
    void repeatedCookieNameKeepsTheLastValue() throws Exception {
        Extracted extracted =
                extract("/", "Cookie: dup=first; other=o; dup=second", "Cookie: dup=third");

        assertThat(extracted.cookies()).containsEntry("dup", "third").containsEntry("other", "o");
    }

    @Test
    @DisplayName("the three maps and the lists inside them are immutable")
    void allMapsAreImmutable() throws Exception {
        Extracted extracted = extract("/?k=1", "X-Multi: a", "Cookie: c=v");

        assertThatThrownBy(() -> extracted.queryParams().put("n", List.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> extracted.queryParams().get("k").add("2"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> extracted.headers().put("n", List.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> extracted.headers().get("x-multi").add("b"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> extracted.cookies().put("n", "v"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
