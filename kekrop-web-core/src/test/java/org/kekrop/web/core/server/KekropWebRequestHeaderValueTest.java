package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.kekrop.web.core.route.HttpVerb;

/**
 * Oracle for how {@link KekropWebRequest#header(String)} and {@link KekropWebRequest#headers(String)} read a
 * header sent over the wire: {@code header} is the whole field value (repeated lines joined with {@code ", "}),
 * {@code headers} the comma-separated items of every line as Jetty's {@code QuotedCSV} parses them. The request
 * is sent as raw bytes to a bare Jetty server and the {@link KekropWebRequest} is built from the live request
 * the way the dispatcher builds it, so the header lines reach the server exactly as written.
 *
 * <p>Pins {@code WEB-CORE-REQUEST-12}.
 *
 * <p>Pins {@code WEB-CORE-REQUEST-13}.
 *
 * <p>Pins {@code WEB-CORE-REQUEST-14}.
 */
@DisplayName("Request header value and item reading")
class KekropWebRequestHeaderValueTest {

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
                                        HttpVerb.GET,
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

    private @NotNull KekropWebRequest send(@NotNull String... headerLines) throws Exception {
        captured.set(null);
        StringBuilder raw = new StringBuilder("GET / HTTP/1.1\r\nHost: localhost\r\n");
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
            socket.getInputStream().readAllBytes();
        }
        KekropWebRequest request = captured.get();
        assertThat(request).as("the handler must have run").isNotNull();
        return request;
    }

    @Test
    @DisplayName("header returns an Accept-Language list whole, not cut at the first comma")
    void headerReturnsAcceptLanguageWhole() throws Exception {
        KekropWebRequest request = send("Accept-Language: de, ru;q=0.9");

        assertThat(request.header("accept-language")).isEqualTo("de, ru;q=0.9");
        assertThat(request.headers("accept-language")).containsExactly("de", "ru;q=0.9");
    }

    @Test
    @DisplayName("header returns a User-Agent with a comma inside parentheses whole")
    void headerReturnsUserAgentWhole() throws Exception {
        KekropWebRequest request = send("User-Agent: Mozilla/5.0 (KHTML, like Gecko)");

        assertThat(request.header("user-agent")).isEqualTo("Mozilla/5.0 (KHTML, like Gecko)");
    }

    @Test
    @DisplayName("header returns a date value with a comma whole")
    void headerReturnsDateWhole() throws Exception {
        KekropWebRequest request = send("If-Modified-Since: Wed, 21 Oct 2015 07:28:00 GMT");

        assertThat(request.header("if-modified-since")).isEqualTo("Wed, 21 Oct 2015 07:28:00 GMT");
    }

    @Test
    @DisplayName(
            "header joins the lines of a repeated header with a comma and a space, headers itemises them")
    void repeatedLinesAreJoinedByHeaderAndItemisedByHeaders() throws Exception {
        KekropWebRequest request = send("Accept-Language: de", "Accept-Language: ru;q=0.9");

        assertThat(request.header("accept-language")).isEqualTo("de, ru;q=0.9");
        assertThat(request.headers("accept-language")).containsExactly("de", "ru;q=0.9");
    }

    @Test
    @DisplayName(
            "header joins repeated lines in arrival order, each line keeping its own inner commas")
    void repeatedLinesKeepArrivalOrderAndInnerCommas() throws Exception {
        KekropWebRequest request = send("X-List: a, b", "X-List: c");

        assertThat(request.header("x-list")).isEqualTo("a, b, c");
        assertThat(request.headers("x-list")).containsExactly("a", "b", "c");
    }

    @Test
    @DisplayName("header neither trims nor unquotes the value")
    void headerKeepsQuotesAndInnerWhitespace() throws Exception {
        KekropWebRequest request = send("X: \"a, b\", c");

        assertThat(request.header("x")).isEqualTo("\"a, b\", c");
    }

    @Test
    @DisplayName("a comma inside a quoted string does not split an item of headers")
    void quotedCommaDoesNotSplitAnItem() throws Exception {
        KekropWebRequest request = send("X: \"a, b\", c");

        assertThat(request.headers("x")).containsExactly("a, b", "c");
    }

    @Test
    @DisplayName("an absent header is null from header and an empty list from headers")
    void absentHeaderIsNullAndEmptyList() throws Exception {
        KekropWebRequest request = send("X-Other: v");

        assertThat(request.header("x-absent")).isNull();
        assertThat(request.headers("x-absent")).isEmpty();
    }

    @Test
    @DisplayName(
            "a header sent with an empty value is the empty string from header and no item from headers")
    void emptyHeaderIsEmptyStringAndNoItem() throws Exception {
        KekropWebRequest request = send("X-Empty:");

        assertThat(request.header("x-empty")).isEmpty();
        assertThat(request.headers("x-empty")).isEmpty();
    }

    @Test
    @DisplayName("an item of headers loses the space and tab around it")
    void itemLosesSurroundingWhitespace() throws Exception {
        KekropWebRequest request = send("X:   a  ,b \t");

        assertThat(request.headers("x")).containsExactly("a", "b");
    }

    @Test
    @DisplayName(
            "an item of headers loses its double quotes, whole or embedded, keeping the text between them")
    void itemLosesItsQuotes() throws Exception {
        assertThat(send("X: a;x=\"1,2\"").headers("x")).containsExactly("a;x=1,2");
        assertThat(send("X: x\"y,z\"w").headers("x")).containsExactly("xy,zw");
    }

    @Test
    @DisplayName("inside quotes a backslash escapes the next character and is dropped")
    void backslashEscapesInsideQuotes() throws Exception {
        assertThat(send("X: \"a\\\"b\"").headers("x")).containsExactly("a\"b");
        assertThat(send("X: \"a\\\\b\"").headers("x")).containsExactly("a\\b");
        assertThat(send("X: \"a\\nb\"").headers("x")).containsExactly("anb");
    }

    @Test
    @DisplayName("an empty item of headers is dropped")
    void emptyItemIsDropped() throws Exception {
        assertThat(send("X: a,,b").headers("x")).containsExactly("a", "b");
        assertThat(send("X: a, \"\", b").headers("x")).containsExactly("a", "b");
        assertThat(send("X: ,").headers("x")).isEmpty();
        assertThat(send("X: \"\"").headers("x")).isEmpty();
    }

    @Test
    @DisplayName("an unterminated quote runs to the end of the value")
    void unterminatedQuoteRunsToTheEnd() throws Exception {
        KekropWebRequest request = send("X: \"unterminated, x");

        assertThat(request.headers("x")).containsExactly("unterminated, x");
    }

    private static @NotNull KekropWebConfig config() {
        return KekropWebConfig.builder().port(0).build();
    }
}
