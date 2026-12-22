package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * {@code KekropWebResponse#writeStored} over real HTTP: the recorded status, every header with every
 * value in order and the body leave exactly as given, and the response carries no header the call did not
 * name.
 */
// Pins WEB-CORE-CAPTURE-5
@DisplayName("writeStored on the wire")
class StoredResponseEndToEndTest {

    private KekropWeb web;
    private HttpClient client;

    @BeforeEach
    void startServer() {
        web = KekropWeb.start(KekropWebConfig.builder().port(0).build());
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopServer() {
        client.close();
        web.close();
    }

    private @NotNull HttpResponse<byte[]> get(@NotNull String path) throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + web.port() + path)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    @DisplayName("the stored status, body and every header value leave in the order the map gives")
    void storedStatusBodyAndHeadersLeaveExactly() throws Exception {
        HttpResponse<byte[]> response = get(StoredResponseRouteRegistrar.STORED_PATH);

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(new String(response.body(), StandardCharsets.UTF_8))
                .isEqualTo("{\"id\":7,\"name\":\"Zoë\"}");
        assertThat(response.headers().allValues("X-Multi"))
                .containsExactly("first", "second", "third");
        assertThat(response.headers().allValues("ETag")).containsExactly("\"v1\"");
        assertThat(response.headers().allValues("Location")).containsExactly("/orders/7");
    }

    @Test
    @DisplayName("a stored Content-Type is sent once, as stored, with no second one added")
    void storedContentTypeIsSentOnce() throws Exception {
        HttpResponse<byte[]> response = get(StoredResponseRouteRegistrar.STORED_PATH);

        assertThat(response.headers().allValues("Content-Type"))
                .containsExactly("application/json");
    }

    @Test
    @DisplayName("the transport computes Content-Length from the UTF-8 bytes of the body")
    void contentLengthIsTheUtf8ByteLength() throws Exception {
        HttpResponse<byte[]> response = get(StoredResponseRouteRegistrar.STORED_PATH);

        byte[] expected = "{\"id\":7,\"name\":\"Zoë\"}".getBytes(StandardCharsets.UTF_8);
        assertThat(response.body()).isEqualTo(expected);
        assertThat(response.headers().firstValue("Content-Length"))
                .hasValue(String.valueOf(expected.length));
    }

    @Test
    @DisplayName(
            "writeStored adds no header of its own: no replay marker and no Content-Type when none is stored")
    void noHeaderOfItsOwn() throws Exception {
        HttpResponse<byte[]> response = get(StoredResponseRouteRegistrar.STORED_EMPTY_PATH);

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.headers().allValues("X-Only")).containsExactly("1");
        assertThat(response.headers().firstValue("Content-Type")).isEmpty();
        assertThat(response.headers().firstValue("Idempotent-Replayed")).isEmpty();
    }

    @Test
    @DisplayName("a null body writes no body")
    void aNullBodyWritesNoBody() throws Exception {
        HttpResponse<byte[]> response = get(StoredResponseRouteRegistrar.STORED_EMPTY_PATH);

        assertThat(response.body()).isEmpty();
    }

    @Test
    @DisplayName("it is write-once like every write: a second writeStored fails fast")
    void aSecondWriteFailsFast() throws Exception {
        StoredResponseRouteRegistrar.SECOND_WRITE_FAILURE.set(null);
        CountDownLatch secondWriteDone = new CountDownLatch(1);
        StoredResponseRouteRegistrar.SECOND_WRITE_DONE.set(secondWriteDone);

        HttpResponse<byte[]> response = get(StoredResponseRouteRegistrar.STORED_TWICE_PATH);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(secondWriteDone.await(10, TimeUnit.SECONDS))
                .as("the handler reached its second write")
                .isTrue();
        assertThat(StoredResponseRouteRegistrar.SECOND_WRITE_FAILURE.get())
                .isInstanceOf(IllegalStateException.class);
    }
}
