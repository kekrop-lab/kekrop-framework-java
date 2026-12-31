package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.kekrop.web.core.config.KekropWebConfig;

/**
 * End-to-end oracle for {@link KekropSocketConnection#close(int, String)}: a real {@link KekropWeb} server,
 * the echo address of {@link EndToEndSocketRegistrar}, and a {@link RawWebSocketClient}, which answers
 * the server's {@code Close} frame only when the test tells it to.
 *
 * <p>Pins {@code WEB-CORE-SOCKET-3}, {@code WEB-CORE-SOCKET-4}, {@code WEB-CORE-SOCKET-18},
 * {@code WEB-CORE-SOCKET-19}, {@code WEB-CORE-SOCKET-20}, {@code WEB-CORE-SOCKET-21},
 * {@code WEB-CORE-SOCKET-22}, {@code WEB-CORE-SOCKET-24}, {@code WEB-CORE-SOCKET-25},
 * {@code WEB-CORE-SOCKET-26}, {@code WEB-CORE-SOCKET-27}, {@code WEB-CORE-SOCKET-28}.
 */
@DisplayName("Closing a socket connection from the server, end to end")
@Timeout(value = 90, unit = TimeUnit.SECONDS)
class SocketServerCloseEndToEndTest {

    private static final long WAIT_SECONDS = 10;

    /** How long a second, wrong {@code onClose} call gets to show up before a count is read. */
    private static final long CLOSE_GRACE_WINDOW_MILLIS = 300;

    private final List<String> probedAddresses = new ArrayList<>();
    private final CapturingLog log = new CapturingLog();
    private Set<Thread> threadsBeforeStart;
    private KekropWeb web;

    @BeforeEach
    void startServer() {
        threadsBeforeStart = Thread.getAllStackTraces().keySet();
        // An idle timeout far above the cut-off bound, so it can never be what ends a connection
        // here.
        web = KekropWeb.start(KekropWebConfig.builder().port(0).idleTimeoutSeconds(120).build());
    }

    @AfterEach
    void stopServer() {
        probedAddresses.forEach(EndToEndSocketRegistrar.PROBES::remove);
        web.close();
    }

    @ParameterizedTest(name = "code {0}")
    @CsvSource({"1000, ''", "3000, bye", "4999, причина закрытия"})
    @DisplayName(
            "the client receives the code and the reason, and onClose runs once, when the connection has ended")
    void theClientReceivesTheCodeAndReason(int statusCode, String reason) throws Exception {
        String address = "/echo/close-code-" + statusCode;
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            KekropSocketConnection connection = opened(probe);

            connection.close(statusCode, reason);

            RawWebSocketClient.Frame close = frame(client);
            assertThat(close.opcode()).isEqualTo(RawWebSocketClient.OPCODE_CLOSE);
            assertThat(close.closeStatus()).isEqualTo(statusCode);
            assertThat(reasonOf(close)).isEqualTo(reason);
            assertThat(probe.closes.get()).isZero();

            client.sendClose(statusCode);

            assertClosedExactlyOnce(probe);
            assertThat(client.read()).isNull();
        }
    }

    @Test
    @DisplayName("every message sent before the call arrives ahead of the close frame")
    void messagesSentBeforeTheCallArrive() throws Exception {
        String address = "/echo/close-after-burst";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        String padding = "x".repeat(16 * 1024);
        try (RawWebSocketClient client = open(address)) {
            KekropSocketConnection connection = opened(probe);

            for (int i = 0; i < 200; i++) {
                connection.send(i + ":" + padding);
            }
            connection.close(4000, "after-the-burst");

            for (int i = 0; i < 200; i++) {
                assertThat(frame(client).text()).isEqualTo("\"" + i + ":" + padding + "\"");
            }
            assertThat(frame(client).closeStatus()).isEqualTo(4000);
            client.sendClose(4000);
            assertClosedExactlyOnce(probe);
        }
    }

    @Test
    @DisplayName("close called inside onOpen reaches the client after the message sent there")
    void closeInsideOnOpen() throws Exception {
        String address = "/echo/close-in-on-open";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        probe.onOpen = connection -> connection.close(4003, "not-now");
        try (RawWebSocketClient client = open(address)) {
            RawWebSocketClient.Frame close = frame(client);

            assertThat(close.closeStatus()).isEqualTo(4003);
            client.sendClose(4003);
            assertClosedExactlyOnce(probe);
        }
    }

    @Test
    @DisplayName(
            "close called inside onMessage closes, and a later send in that callback does nothing")
    void closeInsideOnMessage() throws Exception {
        String address = "/echo/close-in-on-message";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        probe.onMessage = (connection, message) -> connection.close(4004, "enough");
        try (RawWebSocketClient client = open(address)) {
            client.sendText("quit");

            RawWebSocketClient.Frame close = frame(client);

            // The echo handler sends after the hook returns: that send must not have produced a
            // frame.
            assertThat(close.opcode()).isEqualTo(RawWebSocketClient.OPCODE_CLOSE);
            assertThat(close.closeStatus()).isEqualTo(4004);
            client.sendClose(4004);
            assertClosedExactlyOnce(probe);
            assertThat(log.warnings).noneMatch(line -> line.contains(address));
        }
    }

    @Test
    @DisplayName("close returns without waiting for a client that does not answer")
    void closeReturnsAtOnce() throws Exception {
        String address = "/echo/close-returns";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            KekropSocketConnection connection = opened(probe);
            long start = System.nanoTime();

            connection.close(4000, "bye");

            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .isLessThan(Duration.ofSeconds(5));
            assertThat(frame(client).closeStatus()).isEqualTo(4000);
            client.sendClose(4000);
            assertClosedExactlyOnce(probe);
        }
    }

    @Test
    @DisplayName("a client message that arrives after the call does not reach onMessage")
    void aLaterClientMessageIsNotDelivered() throws Exception {
        String address = "/echo/close-late-message";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            opened(probe).close(4000, "bye");
            assertThat(frame(client).closeStatus()).isEqualTo(4000);

            // Sent before the answering Close frame, so the server reads it before the connection
            // ends.
            client.sendText("late");
            client.sendClose(4000);

            assertClosedExactlyOnce(probe);
            assertThat(probe.received).isEmpty();
        }
    }

    @Test
    @DisplayName("close does not wait for a running callback, which then finishes normally")
    void aRunningCallbackFinishesNormally() throws Exception {
        String address = "/echo/close-running-callback";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean finished = new AtomicBoolean();
        probe.onMessage =
                (connection, message) -> {
                    entered.countDown();
                    awaitLatch(release);
                    finished.set(true);
                };
        try (RawWebSocketClient client = open(address)) {
            KekropSocketConnection connection = opened(probe);
            client.sendText("slow");
            assertThat(entered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

            connection.close(4000, "bye");

            assertThat(frame(client).closeStatus()).isEqualTo(4000);
            assertThat(finished.get()).isFalse();
            release.countDown();
            client.sendClose(4000);
            assertClosedExactlyOnce(probe);
            assertThat(finished.get()).isTrue();
            assertThat(probe.received).containsExactly("slow");
            assertThat(log.warnings).noneMatch(line -> line.contains(address));
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("an address send after the call reaches the other connections only")
    void anAddressSendDoesNotReachTheClosedConnection() throws Exception {
        String address = "/echo/close-address-send";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient closing = open(address)) {
            KekropSocketConnection connection = opened(probe);
            try (RawWebSocketClient staying = open(address)) {
                connection.close(4000, "bye");

                KekropWeb.address(address).send("to-the-address");

                assertThat(frame(staying).text()).isEqualTo("\"to-the-address\"");
                assertThat(frame(closing).opcode()).isEqualTo(RawWebSocketClient.OPCODE_CLOSE);
                closing.sendClose(4000);
                assertThat(closing.read()).isNull();
                assertThat(log.warnings).noneMatch(line -> line.contains(address));
            }
        }
    }

    @Test
    @DisplayName("a refused code or reason throws in the caller and the connection keeps working")
    void refusedArgumentsLeaveTheConnectionUntouched() throws Exception {
        String address = "/echo/close-refused";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            KekropSocketConnection connection = opened(probe);

            assertThatThrownBy(() -> connection.close(1001, ""))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> connection.close(4000, "я".repeat(62)))
                    .isInstanceOf(IllegalArgumentException.class);

            client.sendText("ping");
            assertThat(frame(client).text()).isEqualTo("\"echo:ping\"");
            KekropWeb.address(address).send("still-registered");
            assertThat(frame(client).text()).isEqualTo("\"still-registered\"");
            assertThat(probe.closes.get()).isZero();
        }
    }

    @Test
    @DisplayName(
            "a second close, or a close of an ended connection, does nothing and the first code wins")
    void theFirstCloseWins() throws Exception {
        String address = "/echo/close-twice";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            KekropSocketConnection connection = opened(probe);

            connection.close(4001, "first");
            connection.close(4002, "second");

            RawWebSocketClient.Frame close = frame(client);
            assertThat(close.closeStatus()).isEqualTo(4001);
            assertThat(reasonOf(close)).isEqualTo("first");
            client.sendClose(4001);
            assertThat(client.read()).isNull();
            assertClosedExactlyOnce(probe);

            assertThatCode(() -> connection.close(4002, "third")).doesNotThrowAnyException();
            assertThatThrownBy(() -> connection.close(999, ""))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(probe.closes.get()).isEqualTo(1);
            assertThat(log.warnings).noneMatch(line -> line.contains(address));
        }
    }

    @Test
    @DisplayName(
            "close called from many threads at once sends one close frame and ends in one onClose")
    void concurrentCloses() throws Exception {
        String address = "/echo/close-concurrent";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address);
                ExecutorService threads = Executors.newFixedThreadPool(8)) {
            KekropSocketConnection connection = opened(probe);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<?>> calls = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                calls.add(
                        threads.submit(() -> {
                            awaitLatch(go);
                            connection.close(4000, "bye");
                        }));
            }

            go.countDown();
            for (Future<?> call : calls) {
                call.get(WAIT_SECONDS, TimeUnit.SECONDS);
            }

            assertThat(frame(client).closeStatus()).isEqualTo(4000);
            client.sendClose(4000);
            assertThat(client.read()).isNull();
            assertClosedExactlyOnce(probe);
        }
    }

    @Test
    @DisplayName("a client closing at the same moment as the server still gets one onClose")
    void theClientClosesAtTheSameMoment() throws Exception {
        List<EndToEndSocketRegistrar.Probe> probes = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            String address = "/echo/close-crossing-" + i;
            EndToEndSocketRegistrar.Probe probe = probe(address);
            probes.add(probe);
            try (RawWebSocketClient client = open(address)) {
                KekropSocketConnection connection = opened(probe);

                client.sendClose(1000);
                connection.close(4000, "bye");

                assertThat(probe.closed.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
            }
        }

        Thread.sleep(CLOSE_GRACE_WINDOW_MILLIS);
        assertThat(probes).allSatisfy(probe -> assertThat(probe.closes.get()).isEqualTo(1));
    }

    @Test
    @DisplayName(
            "a client that does not answer and a client that does not read are both cut off after 10 seconds")
    void unfinishedConnectionsAreCutOff() throws Exception {
        String silentAddress = "/echo/close-silent";
        String stalledAddress = "/echo/close-stalled";
        EndToEndSocketRegistrar.Probe silent = probe(silentAddress);
        EndToEndSocketRegistrar.Probe stalled = probe(stalledAddress);
        AtomicLong silentEndedAt = new AtomicLong();
        AtomicLong stalledEndedAt = new AtomicLong();
        silent.onClose = () -> silentEndedAt.set(System.nanoTime());
        stalled.onClose = () -> stalledEndedAt.set(System.nanoTime());
        // The stalled client only has to stay connected and never read.
        try (RawWebSocketClient silentClient = open(silentAddress);
                RawWebSocketClient _ =
                        RawWebSocketClient.connect(web.port(), stalledAddress, 4 * 1024)) {
            KekropSocketConnection silentConnection = opened(silent);
            KekropSocketConnection stalledConnection = opened(stalled);
            // Far more than the socket buffers hold, so the close frame stays queued behind it.
            String megabyte = "x".repeat(1024 * 1024);
            for (int i = 0; i < 32; i++) {
                stalledConnection.send(megabyte);
            }
            long start = System.nanoTime();

            silentConnection.close(4000, "bye");
            stalledConnection.close(4000, "bye");

            assertThat(frame(silentClient).closeStatus()).isEqualTo(4000);
            assertThat(silent.closed.await(25, TimeUnit.SECONDS))
                    .as("silent client cut off")
                    .isTrue();
            assertThat(stalled.closed.await(15, TimeUnit.SECONDS))
                    .as("client that does not read cut off")
                    .isTrue();
            assertThat(Duration.ofNanos(silentEndedAt.get() - start))
                    .isBetween(Duration.ofSeconds(9), Duration.ofSeconds(25));
            assertThat(Duration.ofNanos(stalledEndedAt.get() - start))
                    .isBetween(Duration.ofSeconds(9), Duration.ofSeconds(25));
            assertDropped(silentClient);
            assertClosedExactlyOnce(silent);
            assertClosedExactlyOnce(stalled);
        }
    }

    @Test
    @DisplayName(
            "stop() does not wait for a closing connection and leaves no thread keeping the JVM alive")
    void stopDoesNotWaitForAClosingConnection() throws Exception {
        String address = "/echo/close-then-stop";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            opened(probe).close(4000, "bye");
            assertThat(frame(client).closeStatus()).isEqualTo(4000);
            long start = System.nanoTime();

            web.stop();

            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .isLessThan(Duration.ofSeconds(5));
            assertThat(Await.until(() -> threadsKeepingTheJvmAlive().isEmpty(), 5_000))
                    .as("non-daemon threads left behind: %s", threadsKeepingTheJvmAlive())
                    .isTrue();
            // The timer thread is shared by the JVM and may predate this test, so the check above
            // can
            // filter it out: look for it among all live threads.
            assertThat(Thread.getAllStackTraces().keySet())
                    .filteredOn(thread -> thread.getName().equals("kekrop-socket-timer"))
                    .isNotEmpty()
                    .allSatisfy(thread -> assertThat(thread.isDaemon()).isTrue());
        }
    }

    private @NotNull Set<String> threadsKeepingTheJvmAlive() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.isAlive() && !thread.isDaemon())
                .filter(thread -> !threadsBeforeStart.contains(thread))
                .map(Thread::getName)
                .collect(Collectors.toSet());
    }

    private EndToEndSocketRegistrar.@NotNull Probe probe(@NotNull String address) {
        EndToEndSocketRegistrar.Probe probe = new EndToEndSocketRegistrar.Probe();
        EndToEndSocketRegistrar.PROBES.put(address, probe);
        probedAddresses.add(address);
        return probe;
    }

    /** Connects and consumes the welcome message {@code onOpen} sends. */
    private @NotNull RawWebSocketClient open(@NotNull String address) throws IOException {
        RawWebSocketClient client = RawWebSocketClient.connect(web.port(), address);
        assertThat(frame(client).opcode()).isEqualTo(RawWebSocketClient.OPCODE_TEXT);
        return client;
    }

    private static @NotNull KekropSocketConnection opened(
            EndToEndSocketRegistrar.@NotNull Probe probe) throws Exception {
        return probe.opened.get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    private static RawWebSocketClient.@NotNull Frame frame(@NotNull RawWebSocketClient client)
            throws IOException {
        RawWebSocketClient.Frame frame = client.read();
        assertThat(frame).as("a frame before the end of the connection").isNotNull();
        return frame;
    }

    private static @NotNull String reasonOf(RawWebSocketClient.@NotNull Frame close) {
        return new String(close.payload(), 2, close.payload().length - 2, StandardCharsets.UTF_8);
    }

    /** The connection ends, by an end of stream or a reset, with no further frame. */
    private static void assertDropped(@NotNull RawWebSocketClient client) throws IOException {
        try {
            assertThat(client.read()).isNull();
        } catch (SocketException reset) {
            // A reset is a dropped connection too; a read timeout is not a SocketException and
            // fails.
        }
    }

    private static void assertClosedExactlyOnce(EndToEndSocketRegistrar.@NotNull Probe probe)
            throws InterruptedException {
        assertThat(probe.closed.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("onClose ran").isTrue();
        Thread.sleep(CLOSE_GRACE_WINDOW_MILLIS);
        assertThat(probe.closes.get()).isEqualTo(1);
    }

    private static void awaitLatch(@NotNull CountDownLatch latch) {
        try {
            if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("The latch was not released in time.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }
}
