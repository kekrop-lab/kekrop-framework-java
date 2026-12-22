package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * The happy-path oracle for the whole socket-half Jetty adapter: a real {@link KekropWeb}
 * instance, on an OS-assigned ephemeral port, serving the address {@link EndToEndSocketRegistrar}
 * registers via {@code ServiceLoader} discovery — standing in for a {@code kekrop-web-handler}-generated
 * socket dispatcher, the socket-half mirror of {@link KekropWebEndToEndTest}.
 * Verifies the handshake (path-variable binding reaching {@code @OnOpen}), message dispatch, the
 * address-keyed broadcast {@link KekropWeb#address(String)} performs, guaranteed-once cleanup on close,
 * and the {@code 404} rejection of an unregistered address — using the JDK's own {@link
 * java.net.http.HttpClient} WebSocket support, no extra test dependency needed.
 */
class KekropSocketEndToEndTest {

    /**
     * How long a close-count assertion waits, after observing the first {@code @OnClose} call, before
     * reading the counter and asserting it is exactly one — the window a hypothetical second,
     * erroneous invocation would have to occur in. A {@link java.util.concurrent.CountDownLatch} alone
     * only proves "at least once" (a second call decrements nothing observable once the count already
     * reached zero); this grace window plus the {@link AtomicInteger} count together are what actually
     * prove "exactly once".
     */
    private static final long CLOSE_GRACE_WINDOW_MILLIS = 300;

    private KekropWeb web;
    private HttpClient client;

    @BeforeEach
    void startServer() {
        KekropWebConfig config = KekropWebConfig.builder().port(0).build();
        web = KekropWeb.start(config);
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopServer() {
        web.close();
    }

    private @NotNull URI wsUri(@NotNull String pathAndQuery) {
        return URI.create("ws://localhost:" + web.port() + pathAndQuery);
    }

    private @NotNull WebSocket connect(
            @NotNull String pathAndQuery, @NotNull RecordingListener listener) throws Exception {
        return client.newWebSocketBuilder()
                .buildAsync(wsUri(pathAndQuery), listener)
                .get(5, TimeUnit.SECONDS);
    }

    private static void close(@NotNull WebSocket socket) throws Exception {
        socket.sendClose(WebSocket.NORMAL_CLOSURE, "test done").get(5, TimeUnit.SECONDS);
    }

    /**
     * Blocks until {@code closeCount} shows at least one recorded {@code @OnClose} call, or fails after
     * 5 seconds. Never asserts exactness itself — see {@link #CLOSE_GRACE_WINDOW_MILLIS} for the
     * separate step that does.
     */
    // Polling, not a CountDownLatch, by the same deliberate choice EndToEndSocketRegistrar's own
    // CLOSE_COUNTS javadoc records: a latch only proves "at least once" and would let a
    // double-invocation defect sail through unnoticed - this bounded 10ms poll is what lets the
    // exact-count assertion right after this call actually mean something.
    @SuppressWarnings("BusyWait")
    private static void awaitAtLeastOneClose(@NotNull AtomicInteger closeCount)
            throws InterruptedException {
        long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (closeCount.get() == 0) {
            if (System.nanoTime() > deadlineNanos) {
                throw new AssertionError("No onClose call observed within 5 seconds.");
            }
            Thread.sleep(10);
        }
    }

    @Test
    void connectingRunsOnOpenWithThePathVariableAlreadyBound() throws Exception {
        RecordingListener listener = new RecordingListener();
        WebSocket socket = connect("/echo/42", listener);
        try {
            assertThat(listener.nextMessage()).isEqualTo("\"welcome:42\"");
        } finally {
            close(socket);
        }
    }

    @Test
    void aTextMessageReachesOnMessageAndItsReturnValueIsSentBackToTheSender() throws Exception {
        RecordingListener listener = new RecordingListener();
        WebSocket socket = connect("/echo/1", listener);
        try {
            listener.nextMessage(); // the welcome message from onOpen
            socket.sendText("ping", true).get(5, TimeUnit.SECONDS);
            assertThat(listener.nextMessage()).isEqualTo("\"echo:ping\"");
        } finally {
            close(socket);
        }
    }

    @Test
    void kekropWebAddressSendReachesEveryConnectionOnThatAddressAndNoOther() throws Exception {
        RecordingListener listenerA = new RecordingListener();
        RecordingListener listenerB = new RecordingListener();
        RecordingListener listenerElsewhere = new RecordingListener();
        WebSocket socketA = connect("/echo/room-x", listenerA);
        WebSocket socketB = connect("/echo/room-x", listenerB);
        WebSocket socketElsewhere = connect("/echo/room-y", listenerElsewhere);
        try {
            listenerA.nextMessage();
            listenerB.nextMessage();
            listenerElsewhere.nextMessage();

            KekropWeb.address("/echo/room-x").send("broadcast");

            assertThat(listenerA.nextMessage()).isEqualTo("\"broadcast\"");
            assertThat(listenerB.nextMessage()).isEqualTo("\"broadcast\"");
            assertThat(listenerElsewhere.hasNoFurtherMessageWithin(Duration.ofMillis(300)))
                    .isTrue();
        } finally {
            close(socketA);
            close(socketB);
            close(socketElsewhere);
        }
    }

    @Test
    void aClosedConnectionIsRemovedFromTheRegistryAndOnCloseRunsExactlyOnce() throws Exception {
        String address = "/echo/close-test";
        AtomicInteger closeCount = new AtomicInteger();
        EndToEndSocketRegistrar.CLOSE_COUNTS.put(address, closeCount);
        try {
            RecordingListener listener = new RecordingListener();
            WebSocket socket = connect(address, listener);
            listener.nextMessage();

            close(socket);

            awaitAtLeastOneClose(closeCount);
            // The grace window is what turns "at least once" into "exactly once": it gives a
            // hypothetical second, erroneous onClose invocation a real chance to land before this
            // reads the counter - a bare CountDownLatch could never distinguish the two, since a
            // second countDown() on an already-zero latch decrements nothing observable.
            Thread.sleep(CLOSE_GRACE_WINDOW_MILLIS);
            assertThat(closeCount.get()).isEqualTo(1);
            // Registry cleanup: broadcasting to an address nobody is connected to any more must be
            // a
            // silent no-op, never a failure - there is nobody left to fail to reach.
            KekropWeb.address(address).send("nobody-should-receive-this");
        } finally {
            EndToEndSocketRegistrar.CLOSE_COUNTS.remove(address);
        }
    }

    @Test
    void aConnectionDroppedWithoutACloseHandshakeIsStillRemovedAndOnCloseStillRunsExactlyOnce()
            throws Exception {
        // WebSocket#abort() closes the input/output abruptly and sends no Close frame - the one
        // client
        // action that genuinely drives the server's onWebSocketError path (a dropped TCP
        // connection,
        // never onWebSocketClose), unlike every other test here, which uses an ordinary close
        // handshake.
        // This proves Jetty actually routes a dropped
        // connection to onWebSocketError, which a unit test constructing SocketConnectionListener
        // by
        // hand could only assume.
        String address = "/echo/abort-test";
        AtomicInteger closeCount = new AtomicInteger();
        EndToEndSocketRegistrar.CLOSE_COUNTS.put(address, closeCount);
        try {
            RecordingListener listener = new RecordingListener();
            WebSocket socket = connect(address, listener);
            listener.nextMessage();

            socket.abort();

            awaitAtLeastOneClose(closeCount);
            // Same reasoning as the clean-close test above: the grace window is what proves
            // "exactly
            // once", not merely "at least once".
            Thread.sleep(CLOSE_GRACE_WINDOW_MILLIS);
            assertThat(closeCount.get()).isEqualTo(1);
            // Registry cleanup: broadcasting to an address nobody is connected to any more must be
            // a
            // silent no-op, never a failure - there is nobody left to fail to reach.
            KekropWeb.address(address).send("nobody-should-receive-this");
        } finally {
            EndToEndSocketRegistrar.CLOSE_COUNTS.remove(address);
        }
    }

    @Test
    void connectingToAnUnregisteredAddressIsRejected() {
        assertThatThrownBy(() -> connect("/no-such-socket", new RecordingListener()))
                .hasCauseInstanceOf(IOException.class);
    }

    /**
     * Collects every complete text message a connection receives, in order, for a test to poll.
     * Overrides only {@link #onText} — the default {@link WebSocket.Listener#onOpen} already requests
     * the first message, and this class re-requests one more after every complete message it records.
     */
    private static final class RecordingListener implements WebSocket.Listener {

        private final @NotNull BlockingQueue<String> messages = new LinkedBlockingQueue<>();

        @Override
        public @Nullable CompletionStage<?> onText(
                @NotNull WebSocket webSocket, @NotNull CharSequence data, boolean last) {
            if (last) {
                messages.add(data.toString());
            }
            webSocket.request(1);
            // null is the JDK's own documented convention here (WebSocket.Listener#onText), treated
            // as
            // if CompletableFuture.completedFuture(null) had been returned.
            return null;
        }

        @NotNull
        String nextMessage() throws InterruptedException {
            String message = messages.poll(5, TimeUnit.SECONDS);
            if (message == null) {
                throw new AssertionError("No socket message received within 5 seconds.");
            }
            return message;
        }

        boolean hasNoFurtherMessageWithin(@NotNull Duration duration) throws InterruptedException {
            return messages.poll(duration.toMillis(), TimeUnit.MILLISECONDS) == null;
        }
    }
}
