package org.kekrop.web.core.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.kekrop.web.core.server.EndToEndSocketRegistrar.ALIVE_LONG_PREFIX;
import static org.kekrop.web.core.server.EndToEndSocketRegistrar.ALIVE_PATIENT_PREFIX;
import static org.kekrop.web.core.server.EndToEndSocketRegistrar.ALIVE_PREFIX;
import static org.kekrop.web.core.server.EndToEndSocketRegistrar.ALIVE_SLOW_PREFIX;
import static org.kekrop.web.core.server.EndToEndSocketRegistrar.KEEP_ALIVE_CLOSE_CODE;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.ref.WeakReference;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Delayed;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.problem.ProblemDetails;

/**
 * End-to-end oracle for the keep-alive of a socket connection: a real {@link KekropWeb} server, the
 * addresses of {@link EndToEndSocketRegistrar} with and without a keep-alive, and a
 * {@link RawWebSocketClient}, which answers a ping only when the test tells it to.
 *
 * <p>The keep-alives are an interval of one or three seconds and three seconds to answer. A client
 * that is meant to answer does so as soon as it reads the ping, so only a stall of several seconds
 * can make it late. Upper limits are generous.
 *
 * <p>Pins {@code WEB-CORE-KEEPALIVE-3}, {@code WEB-CORE-KEEPALIVE-4},
 * {@code WEB-CORE-KEEPALIVE-5}, {@code WEB-CORE-KEEPALIVE-6}, {@code WEB-CORE-KEEPALIVE-7},
 * {@code WEB-CORE-KEEPALIVE-8}, {@code WEB-CORE-KEEPALIVE-9}, {@code WEB-CORE-KEEPALIVE-10},
 * {@code WEB-CORE-KEEPALIVE-11}, {@code WEB-CORE-KEEPALIVE-12}, {@code WEB-CORE-KEEPALIVE-13},
 * {@code WEB-CORE-KEEPALIVE-14}, {@code WEB-CORE-KEEPALIVE-15}, {@code WEB-CORE-KEEPALIVE-16},
 * {@code WEB-CORE-KEEPALIVE-17}, {@code WEB-CORE-KEEPALIVE-18}, {@code WEB-CORE-SOCKET-4}.
 */
@DisplayName("The keep-alive of a socket connection, end to end")
@Timeout(value = 90, unit = TimeUnit.SECONDS)
class SocketKeepAliveEndToEndTest {

    private static final long WAIT_SECONDS = 20;

    /** How long a second, wrong {@code onClose} call gets to show up before a count is read. */
    private static final long CLOSE_GRACE_WINDOW_MILLIS = 300;

    /** An idle timeout far above the length of any test, so it never ends a connection. */
    private static final int NEVER_IDLE_SECONDS = 120;

    private final List<String> probedAddresses = new ArrayList<>();
    private final CapturingLog log = new CapturingLog();
    private KekropWeb web;

    @AfterEach
    void stopServer() {
        probedAddresses.forEach(EndToEndSocketRegistrar.PROBES::remove);
        if (web != null) {
            web.close();
        }
    }

    @Test
    @DisplayName(
            "a ping arrives one interval after the connection opened and then at that interval")
    void pingsArriveAtTheInterval() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "interval";
        long connecting = System.nanoTime();
        try (RawWebSocketClient client = open(address)) {
            for (int ping = 1; ping <= 4; ping++) {
                answer(client, ping(client));

                // The n-th ping cannot leave before n intervals have passed.
                assertThat(since(connecting))
                        .as("time of ping %s", ping)
                        .isGreaterThanOrEqualTo(Duration.ofMillis(ping * 1000L - 100));
            }
            assertThat(since(connecting)).isLessThan(Duration.ofSeconds(30));
        }
    }

    @Test
    @DisplayName(
            "a client that does not answer gets one ping, then the close code, then onClose once")
    void aClientThatDoesNotAnswerIsClosed() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "no-answer";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            ping(client);
            long pinged = System.nanoTime();

            RawWebSocketClient.Frame close = frame(client);

            // No second ping while the first is unanswered: the next frame is the close.
            assertThat(close.opcode()).isEqualTo(RawWebSocketClient.OPCODE_CLOSE);
            assertThat(close.closeStatus()).isEqualTo(KEEP_ALIVE_CLOSE_CODE);
            assertThat(reasonOf(close)).isNotBlank();
            assertThat(reasonOf(close).getBytes(StandardCharsets.UTF_8))
                    .hasSizeLessThanOrEqualTo(123);
            assertThat(since(pinged)).isBetween(Duration.ofSeconds(2), Duration.ofSeconds(20));
            client.sendClose(KEEP_ALIVE_CLOSE_CODE);
            assertClosedExactlyOnce(probe);
            assertDropped(client);
        }
    }

    @Test
    @DisplayName("the reason of the keep-alive close is the same for every connection")
    void theReasonIsFixed() throws Exception {
        start(NEVER_IDLE_SECONDS);
        try (RawWebSocketClient first = open(ALIVE_PREFIX + "reason-first");
                RawWebSocketClient second = open(ALIVE_PREFIX + "reason-second")) {
            ping(first);
            ping(second);

            String firstReason = reasonOf(frame(first));
            String secondReason = reasonOf(frame(second));

            assertThat(firstReason).isNotBlank().isEqualTo(secondReason);
        }
    }

    @Test
    @DisplayName(
            "a client that is gone leaves the registry at the close and is cut off after the bound")
    void aClientThatIsGoneIsCutOff() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "gone";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        double baseline = metric("ws_connections_active");
        try (RawWebSocketClient client = open(address)) {
            ping(client);
            assertThat(frame(client).closeStatus()).isEqualTo(KEEP_ALIVE_CLOSE_CODE);
            long closing = System.nanoTime();

            KekropWeb.address(address).send("to-the-address");

            assertThat(metric("ws_connections_active")).isEqualTo(baseline);
            assertThat(probe.closes.get()).isZero();
            assertThat(probe.closed.await(40, TimeUnit.SECONDS)).as("cut off").isTrue();
            assertThat(since(closing)).isGreaterThan(Duration.ofSeconds(8));
            // Nothing follows the close frame, the address send included.
            assertDropped(client);
            assertClosedExactlyOnce(probe);
        }
    }

    @Test
    @DisplayName("a client that answers stays open for several periods with no message")
    void aClientThatAnswersStaysOpen() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "answers";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            int pings = answerPingsFor(client, Duration.ofSeconds(10));

            assertThat(pings).isGreaterThanOrEqualTo(3);
            assertEchoes(client);
            assertThat(probe.closes.get()).isZero();
        }
    }

    @Test
    @DisplayName("a late answer within the time keeps the connection, and no second ping goes out")
    void aLateAnswerWithinTheTimeCounts() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "late";
        try (RawWebSocketClient client = open(address)) {
            for (int round = 0; round < 3; round++) {
                RawWebSocketClient.Frame ping = ping(client);

                // Longer than the interval, shorter than the time to answer.
                assertSilent(client, Duration.ofMillis(1500));
                answer(client, ping);
            }

            assertEchoes(client);
        }
    }

    @Test
    @DisplayName("a pong with another payload than the ping's answers it")
    void anyPongAnswers() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "any-pong";
        try (RawWebSocketClient client = open(address)) {
            for (int round = 0; round < 6; round++) {
                ping(client);

                client.send(
                        RawWebSocketClient.OPCODE_PONG,
                        ("unrelated-" + round).getBytes(StandardCharsets.UTF_8));
            }

            assertEchoes(client);
        }
    }

    @Test
    @DisplayName("a pong nobody asked for breaks nothing and does not answer a later ping")
    void anUnaskedPongChangesNothing() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "unasked";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            client.send(RawWebSocketClient.OPCODE_PONG, new byte[] {1, 2, 3});
            client.send(RawWebSocketClient.OPCODE_PONG, new byte[0]);
            assertEchoes(client);
            assertThat(probe.closes.get()).isZero();
            assertThat(log.warnings).noneMatch(line -> line.contains(address));

            ping(client);

            assertThat(frame(client).closeStatus()).isEqualTo(KEEP_ALIVE_CLOSE_CODE);
        }
    }

    @ParameterizedTest(name = "a ping waiting when the message is sent: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("a client that answers survives an onMessage longer than the time to answer")
    void aSlowOnMessageDoesNotCountAgainstTheClient(boolean pingWaiting) throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "slow-message-" + pingWaiting;
        EndToEndSocketRegistrar.Probe probe = probe(address);
        probe.onMessage =
                (connection, message) -> {
                    if (message.equals("slow")) {
                        pause(Duration.ofSeconds(8));
                    }
                };
        try (RawWebSocketClient client = open(address)) {
            RawWebSocketClient.Frame ping = pingWaiting ? ping(client) : null;
            client.sendText("slow");
            if (ping != null) {
                // Sent after the message, so the server reads it only when onMessage has returned.
                answer(client, ping);
            }

            RawWebSocketClient.Frame next = answerPingsUntilNotAPing(client);

            assertThat(next.opcode()).isEqualTo(RawWebSocketClient.OPCODE_TEXT);
            assertThat(next.text()).isEqualTo("\"echo:slow\"");
            answerPingsFor(client, Duration.ofSeconds(5));
            assertEchoes(client);
            assertThat(probe.closes.get()).isZero();
        }
    }

    @Test
    @DisplayName("a client that answers survives an onOpen longer than the time to answer")
    void aSlowOnOpenDoesNotCountAgainstTheClient() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "slow-open";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        probe.onOpen = connection -> pause(Duration.ofSeconds(8));
        try (RawWebSocketClient client = open(address)) {
            answerPingsFor(client, Duration.ofSeconds(12));

            assertEchoes(client);
            assertThat(probe.closes.get()).isZero();
        }
    }

    @Test
    @DisplayName("a silent client is not closed while a callback runs, and is closed after it")
    void theTimeToAnswerDoesNotRunDuringACallback() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "silent-slow-message";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        probe.onMessage =
                (connection, message) -> {
                    entered.countDown();
                    awaitLatch(release);
                };
        try (RawWebSocketClient client = open(address)) {
            ping(client);
            client.sendText("slow");
            assertThat(entered.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

            assertSilent(client, Duration.ofSeconds(6));
            release.countDown();

            assertThat(frame(client).text()).isEqualTo("\"echo:slow\"");
            assertThat(frame(client).closeStatus()).isEqualTo(KEEP_ALIVE_CLOSE_CODE);
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName("a client that keeps sending messages and never answers a ping is closed")
    void messagesDoNotKeepAClientThatDoesNotAnswer() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "talks-no-answer";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        CountDownLatch done = new CountDownLatch(1);
        try (RawWebSocketClient client = open(address)) {
            ping(client);
            long pinged = System.nanoTime();
            // Far more often than once a second: a second added at every callback never runs out.
            Thread sender = Thread.ofVirtual().start(() -> sendUntil(done, client));

            RawWebSocketClient.Frame frame = frame(client);
            while (frame.opcode() == RawWebSocketClient.OPCODE_TEXT) {
                assertThat(since(pinged)).as("still open").isLessThan(Duration.ofSeconds(15));
                frame = frame(client);
            }
            done.countDown();
            sender.join();

            assertThat(frame.opcode()).isEqualTo(RawWebSocketClient.OPCODE_CLOSE);
            assertThat(frame.closeStatus()).isEqualTo(KEEP_ALIVE_CLOSE_CODE);
            assertThat(since(pinged)).isBetween(Duration.ofSeconds(2), Duration.ofSeconds(15));
            assertThat(probe.received).hasSizeGreaterThan(5);
        } finally {
            done.countDown();
        }
    }

    @Test
    @DisplayName("the idle timeout does not close a client that answers, also below the interval")
    void theIdleTimeoutDoesNotCloseAConnectionWithAKeepAlive() throws Exception {
        start(1);
        String address = ALIVE_SLOW_PREFIX + "idle";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            int pings = answerPingsFor(client, Duration.ofSeconds(10));

            assertThat(pings).isGreaterThanOrEqualTo(2);
            assertEchoes(client);
            assertThat(probe.closes.get()).isZero();
        }
    }

    @Test
    @DisplayName("a silent client gets the keep-alive code, not the idle timeout's")
    void aSilentClientGetsTheKeepAliveCodeDespiteAShortIdleTimeout() throws Exception {
        start(1);
        String address = ALIVE_SLOW_PREFIX + "idle-silent";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            ping(client);

            RawWebSocketClient.Frame close = frame(client);

            assertThat(close.closeStatus()).isEqualTo(KEEP_ALIVE_CLOSE_CODE);
            client.sendClose(KEEP_ALIVE_CLOSE_CODE);
            assertClosedExactlyOnce(probe);
        }
    }

    @ParameterizedTest(name = "the client answers the close frame: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("without a keep-alive the idle timeout closes a silent connection with 1001")
    void theIdleTimeoutClosesASilentConnectionWithoutAKeepAlive(boolean answers) throws Exception {
        start(2);
        String address = "/echo/idle-" + answers;
        EndToEndSocketRegistrar.Probe probe = probe(address);
        long connecting = System.nanoTime();
        try (RawWebSocketClient client = open(address)) {
            RawWebSocketClient.Frame close = frame(client);

            assertThat(close.closeStatus()).isEqualTo(1001);
            assertThat(since(connecting))
                    .isBetween(Duration.ofMillis(1900), Duration.ofSeconds(20));
            if (answers) {
                client.sendClose(1001);
            }
            assertClosedExactlyOnce(probe);
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
            strings = {
                "a ping of the client",
                "a pong of the client",
                "a binary frame of the client",
                "a message of the server"
            })
    @DisplayName("without a keep-alive a frame in either direction starts the idle time again")
    void aFrameStartsTheIdleTimeAgain(String traffic) throws Exception {
        start(3);
        String address = "/echo/idle-" + traffic.replace(' ', '-');
        EndToEndSocketRegistrar.Probe probe = probe(address);
        AtomicReference<Long> lastSent = new AtomicReference<>(System.nanoTime());
        try (RawWebSocketClient client = open(address)) {
            // Frames for twice the idle timeout, far closer together than it.
            Thread sender =
                    Thread.ofVirtual()
                            .start(() -> {
                                for (int i = 0; i < 12; i++) {
                                    pause(Duration.ofMillis(500));
                                    lastSent.set(System.nanoTime());
                                    sendTraffic(traffic, client, address);
                                }
                            });

            RawWebSocketClient.Frame frame = frame(client);
            while (frame.opcode() != RawWebSocketClient.OPCODE_CLOSE) {
                frame = frame(client);
            }

            assertThat(sender.isAlive()).as("closed while frames were still passing").isFalse();
            assertThat(since(lastSent.get())).isGreaterThan(Duration.ofMillis(2500));
            assertThat(frame.closeStatus()).isEqualTo(1001);
            assertClosedExactlyOnce(probe);
        }
    }

    @Test
    @DisplayName("a socket without a keep-alive is sent no ping")
    void aSocketWithoutAKeepAliveGetsNoPing() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = "/echo/no-ping";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address);
                RawWebSocketClient alive = open(ALIVE_PREFIX + "beside-no-ping")) {
            answerPingsFor(alive, Duration.ofSeconds(4));

            assertSilent(client, Duration.ofSeconds(1));
            assertEchoes(client);
            assertThat(probe.closes.get()).isZero();
        }
    }

    @Test
    @DisplayName("pings and pongs reach neither onMessage nor the message counters")
    void pingsAndPongsAreNotMessages() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "not-messages";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            double in = metric("ws_messages_in_total");
            double out = metric("ws_messages_out_total");

            for (int ping = 0; ping < 3; ping++) {
                answer(client, ping(client));
            }
            client.send(RawWebSocketClient.OPCODE_PING, new byte[] {7});
            client.send(RawWebSocketClient.OPCODE_PONG, new byte[] {8});
            assertEchoes(client);

            // The echo is the one message in each direction.
            assertThat(probe.received).containsExactly("still-open");
            assertThat(metric("ws_messages_in_total")).isEqualTo(in + 1.0);
            assertThat(metric("ws_messages_out_total")).isEqualTo(out + 1.0);
        }
    }

    @ParameterizedTest(name = "a ping waiting at the close: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("after a server close no ping goes out and the keep-alive does not close again")
    void nothingRunsForAClosingConnection(boolean pingWaiting) throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_PREFIX + "closing-" + pingWaiting;
        EndToEndSocketRegistrar.Probe probe = probe(address);
        try (RawWebSocketClient client = open(address)) {
            KekropSocketConnection connection = probe.opened.get(WAIT_SECONDS, TimeUnit.SECONDS);
            if (pingWaiting) {
                ping(client);
            }

            connection.close(4000, "bye");

            RawWebSocketClient.Frame close = frame(client);
            while (close.opcode() == RawWebSocketClient.OPCODE_PING) {
                close = frame(client);
            }
            assertThat(close.closeStatus()).isEqualTo(4000);
            // The server ends its side behind the close frame: no ping can follow it.
            assertDropped(client);
            // Longer than the interval and the time to answer together, shorter than the cut-off.
            assertThat(probe.closed.await(5, TimeUnit.SECONDS)).isFalse();
            assertThat(log.warnings).noneMatch(line -> line.contains(address));
            client.sendClose(4000);
            assertClosedExactlyOnce(probe);
        }
    }

    @Test
    @DisplayName("a connection closed inside onOpen is not closed again by the keep-alive")
    void nothingRunsForAConnectionClosedInOnOpen() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = ALIVE_LONG_PREFIX + "closed-in-open";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        List<Delayed> before = SocketTimer.pendingActions();
        probe.onOpen = connection -> connection.close(4000, "bye");
        try (RawWebSocketClient client = open(address)) {
            assertThat(frame(client).closeStatus()).isEqualTo(4000);
            // The server ends its side behind the close frame: no ping can follow it.
            assertDropped(client);
            // Only the cut-off may be left.
            assertThat(keepAliveActionsSince(before)).isEmpty();
            client.sendClose(4000);
            assertClosedExactlyOnce(probe);
        }
    }

    @ParameterizedTest(name = "{0}, ping waiting: {1}")
    @CsvSource({"/alive-long/, false", "/alive-patient/, true"})
    @DisplayName("a server close leaves nothing of the keep-alive on the timer")
    void aServerCloseLeavesNothingOnTheTimer(String prefix, boolean pingWaiting) throws Exception {
        start(NEVER_IDLE_SECONDS);
        String address = prefix + "timer";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        List<Delayed> before = SocketTimer.pendingActions();
        try (RawWebSocketClient client = open(address)) {
            KekropSocketConnection connection = probe.opened.get(WAIT_SECONDS, TimeUnit.SECONDS);
            if (pingWaiting) {
                ping(client);
            }
            // The next ping, or the check of the unanswered one, is a minute away.
            assertThat(keepAliveActionsSince(before)).hasSize(1);

            connection.close(4000, "bye");

            assertThat(keepAliveActionsSince(before)).isEmpty();
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
            strings = {
                EndToEndSocketRegistrar.BROKEN_EXCEPTION_ADDRESS,
                EndToEndSocketRegistrar.BROKEN_LINKAGE_ADDRESS
            })
    @DisplayName("a keepAlive that throws is answered 500 and no connection opens")
    void aFailingKeepAliveIsAnswered500(String address) throws Exception {
        start(NEVER_IDLE_SECONDS);
        int opens = EndToEndSocketRegistrar.BROKEN_OPENS.get();
        double active = metric("ws_connections_active");

        String[] answer = upgrade(address);

        assertThat(answer[0]).contains(" 500");
        assertThat(answer[1])
                .isEqualTo(KekropJson.writeValueAsString(ProblemDetails.internalServerError()));
        assertThat(log.warnings)
                .anyMatch(
                        line -> line.contains("in socket keepAlive for address '" + address + "'"));
        assertThat(EndToEndSocketRegistrar.BROKEN_OPENS.get()).isEqualTo(opens);
        assertThat(metric("ws_connections_active")).isEqualTo(active);
    }

    @Test
    @DisplayName("a refusal by onConnect stays that refusal and keepAlive is not read")
    void aRefusalDoesNotReadTheKeepAlive() throws Exception {
        start(NEVER_IDLE_SECONDS);

        String[] answer = upgrade(EndToEndSocketRegistrar.BROKEN_REFUSED_ADDRESS);

        assertThat(answer[0]).contains(" 401");
        assertThat(answer[1])
                .isEqualTo(
                        KekropJson.writeValueAsString(
                                ProblemDetails.of(
                                        401, "Unauthorized", "No token.", "UNAUTHORIZED")));
        assertThat(log.warnings).noneMatch(line -> line.contains("keepAlive"));
    }

    @Test
    @DisplayName(
            "an ended connection has its idle timeout back: a client that closed and reads no more is dropped")
    void theIdleTimeoutIsBackAfterTheConnectionEnded() throws Exception {
        start(2);
        String address = ALIVE_LONG_PREFIX + "restored";
        EndToEndSocketRegistrar.Probe probe = probe(address);
        String megabyte = "x".repeat(1024 * 1024);
        int messages = 32;
        try (RawWebSocketClient client =
                RawWebSocketClient.connect(web.port(), address, 4 * 1024)) {
            client.readTimeout(Duration.ofSeconds(WAIT_SECONDS));
            assertThat(frame(client).opcode()).isEqualTo(RawWebSocketClient.OPCODE_TEXT);
            KekropSocketConnection connection = probe.opened.get(WAIT_SECONDS, TimeUnit.SECONDS);
            // Far more than the socket buffers hold, so the server's write stalls.
            for (int i = 0; i < messages; i++) {
                connection.send(megabyte);
            }
            client.sendClose(1000);
            assertThat(probe.closed.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

            // Several idle timeouts with nothing read.
            pause(Duration.ofSeconds(8));

            assertThat(messagesUntilTheDrop(client)).isLessThan(messages);
        }
    }

    /** Reads what is left; fails on a {@code Close} frame, which only a kept connection delivers. */
    private static int messagesUntilTheDrop(@NotNull RawWebSocketClient client) throws IOException {
        int read = 0;
        try {
            for (RawWebSocketClient.Frame frame = client.read();
                    frame != null;
                    frame = client.read()) {
                assertThat(frame.opcode()).isEqualTo(RawWebSocketClient.OPCODE_TEXT);
                read++;
            }
        } catch (SocketException | EOFException dropped) {
            // A reset, or an end inside a frame, is a dropped connection too.
        }
        return read;
    }

    /** New timer actions further away than any cut-off (10 seconds): those of a keep-alive. */
    private static @NotNull List<Delayed> keepAliveActionsSince(@NotNull List<Delayed> before) {
        Set<Delayed> known = Collections.newSetFromMap(new IdentityHashMap<>());
        known.addAll(before);
        return SocketTimer.pendingActions().stream()
                .filter(action -> !known.contains(action))
                .filter(action -> action.getDelay(TimeUnit.SECONDS) > 15)
                .toList();
    }

    /** The status line and the body of the answer to an upgrade request. */
    private String @NotNull [] upgrade(@NotNull String path) throws IOException {
        try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), web.port())) {
            socket.setSoTimeout(10_000);
            socket.getOutputStream()
                    .write(
                            ("GET "
                                            + path
                                            + " HTTP/1.1\r\nHost: localhost:"
                                            + web.port()
                                            + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                                            + "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n"
                                            + "Sec-WebSocket-Version: 13\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            while (!head.toString(StandardCharsets.ISO_8859_1).endsWith("\r\n\r\n")) {
                int next = in.read();
                assertThat(next).as("an HTTP answer").isNotNegative();
                head.write(next);
            }
            String headers = head.toString(StandardCharsets.ISO_8859_1);
            int length =
                    headers.lines()
                            .filter(line ->
                                    line.toLowerCase(Locale.ROOT).startsWith("content-length:"))
                            .mapToInt(line -> Integer.parseInt(line.substring(15).trim()))
                            .findFirst()
                            .orElse(0);
            return new String[] {
                headers.lines().findFirst().orElseThrow(),
                new String(in.readNBytes(length), StandardCharsets.UTF_8)
            };
        }
    }

    @ParameterizedTest(name = "{0}, ping waiting: {1}")
    @CsvSource({"/alive-long/, false", "/alive-patient/, true"})
    @DisplayName("nothing holds a connection with a keep-alive once it has ended")
    void anEndedConnectionIsNotReferenced(String prefix, boolean pingWaiting) throws Exception {
        start(NEVER_IDLE_SECONDS);
        assertThat(prefix).isIn(ALIVE_LONG_PREFIX, ALIVE_PATIENT_PREFIX);
        WeakReference<KekropSocketConnection> connection =
                endedConnection(prefix + "released", pingWaiting);

        boolean released =
                Await.until(
                        () -> {
                            wakeTheSelectors();
                            System.gc();
                            return connection.get() == null;
                        },
                        15_000);

        assertThat(released).as("the ended connection is no longer reachable").isTrue();
    }

    /**
     * Opens a connection and ends it. The probe holds the connection through its future, so it lives
     * in this frame only and is taken off the registrar before returning.
     */
    private @NotNull WeakReference<KekropSocketConnection> endedConnection(
            @NotNull String address, boolean pingWaiting) throws Exception {
        EndToEndSocketRegistrar.Probe probe = probe(address);
        WeakReference<KekropSocketConnection> connection;
        try (RawWebSocketClient client = open(address)) {
            connection = weaklyOpened(probe);
            if (pingWaiting) {
                ping(client);
            }
        }
        assertThat(probe.closed.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
        EndToEndSocketRegistrar.PROBES.remove(address);
        return connection;
    }

    @Test
    @DisplayName("a slow or stuck connection does not delay the pings of the others")
    void aStuckConnectionDoesNotDelayTheOthers() throws Exception {
        start(NEVER_IDLE_SECONDS);
        String stalledAddress = ALIVE_PREFIX + "stalled";
        String busyAddress = ALIVE_PREFIX + "busy";
        String slowCloseAddress = ALIVE_PREFIX + "slow-close";
        EndToEndSocketRegistrar.Probe stalled = probe(stalledAddress);
        EndToEndSocketRegistrar.Probe busy = probe(busyAddress);
        EndToEndSocketRegistrar.Probe slowClose = probe(slowCloseAddress);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch closing = new CountDownLatch(1);
        busy.onMessage = (connection, message) -> awaitLatch(release);
        slowClose.onClose =
                () -> {
                    closing.countDown();
                    awaitLatch(release);
                };
        // The stalled client only has to stay connected and never read.
        try (RawWebSocketClient _ =
                        RawWebSocketClient.connect(web.port(), stalledAddress, 4 * 1024);
                RawWebSocketClient busyClient = open(busyAddress);
                RawWebSocketClient slowCloseClient = open(slowCloseAddress)) {
            KekropSocketConnection stalledConnection =
                    stalled.opened.get(WAIT_SECONDS, TimeUnit.SECONDS);
            // Far more than the socket buffers hold, so every later frame stays queued behind it.
            String megabyte = "x".repeat(1024 * 1024);
            for (int i = 0; i < 32; i++) {
                stalledConnection.send(megabyte);
            }
            busyClient.sendText("block");
            ping(slowCloseClient);
            assertThat(frame(slowCloseClient).closeStatus()).isEqualTo(KEEP_ALIVE_CLOSE_CODE);
            slowCloseClient.sendClose(KEEP_ALIVE_CLOSE_CODE);
            assertThat(closing.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

            try (RawWebSocketClient healthy = open(ALIVE_PREFIX + "healthy")) {
                long start = System.nanoTime();
                for (int ping = 0; ping < 6; ping++) {
                    answer(healthy, ping(healthy));
                }

                assertThat(since(start)).isLessThan(Duration.ofSeconds(20));
            }
            // The client that does not read is closed by its keep-alive and then cut off.
            assertThat(stalled.closed.await(40, TimeUnit.SECONDS)).isTrue();
        } finally {
            release.countDown();
        }
    }

    @Test
    @DisplayName(
            "stop() stays immediate with keep-alives running and no thread of theirs keeps the JVM alive")
    void stopStaysImmediate() throws Exception {
        Set<Thread> before = Thread.getAllStackTraces().keySet();
        start(NEVER_IDLE_SECONDS);
        try (RawWebSocketClient answering = open(ALIVE_PREFIX + "stop-answering");
                RawWebSocketClient waiting = open(ALIVE_PATIENT_PREFIX + "stop-waiting")) {
            answer(answering, ping(answering));
            ping(waiting);
            long start = System.nanoTime();

            web.stop();

            assertThat(since(start)).isLessThan(Duration.ofSeconds(5));
            assertThat(Await.until(() -> keepingTheJvmAlive(before).isEmpty(), 5_000))
                    .as("non-daemon threads left behind: %s", keepingTheJvmAlive(before))
                    .isTrue();
            // A timer thread may be shared by the JVM and predate this test, so look at all of
            // them.
            assertThat(Thread.getAllStackTraces().keySet())
                    .filteredOn(thread -> thread.getName().startsWith("kekrop-"))
                    .allSatisfy(thread -> assertThat(thread.isDaemon()).isTrue());
        }
    }

    private void start(int idleTimeoutSeconds) {
        web =
                KekropWeb.start(
                        KekropWebConfig.builder()
                                .port(0)
                                .idleTimeoutSeconds(idleTimeoutSeconds)
                                .build());
    }

    private static @NotNull Set<String> keepingTheJvmAlive(@NotNull Set<Thread> before) {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.isAlive() && !thread.isDaemon())
                .filter(thread -> !before.contains(thread))
                .map(Thread::getName)
                .collect(Collectors.toSet());
    }

    private EndToEndSocketRegistrar.@NotNull Probe probe(@NotNull String address) {
        EndToEndSocketRegistrar.Probe probe = new EndToEndSocketRegistrar.Probe();
        EndToEndSocketRegistrar.PROBES.put(address, probe);
        probedAddresses.add(address);
        return probe;
    }

    /**
     * Jetty's idle selector thread keeps a reference to the last key it looked at until it wakes
     * again, so a fresh connection is what frees an ended one.
     */
    private void wakeTheSelectors() {
        try (RawWebSocketClient other = RawWebSocketClient.connect(web.port(), "/echo/wake")) {
            other.read();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** A method of its own, so no local of the test holds the connection strongly. */
    private static @NotNull WeakReference<KekropSocketConnection> weaklyOpened(
            EndToEndSocketRegistrar.@NotNull Probe probe) throws Exception {
        return new WeakReference<>(probe.opened.get(WAIT_SECONDS, TimeUnit.SECONDS));
    }

    /** Connects and consumes the welcome message {@code onOpen} sends. */
    private @NotNull RawWebSocketClient open(@NotNull String address) throws IOException {
        RawWebSocketClient client = RawWebSocketClient.connect(web.port(), address);
        client.readTimeout(Duration.ofSeconds(WAIT_SECONDS));
        assertThat(frame(client).opcode()).isEqualTo(RawWebSocketClient.OPCODE_TEXT);
        return client;
    }

    private static RawWebSocketClient.@NotNull Frame frame(@NotNull RawWebSocketClient client)
            throws IOException {
        RawWebSocketClient.Frame frame = client.read();
        assertThat(frame).as("a frame before the end of the connection").isNotNull();
        return frame;
    }

    private static RawWebSocketClient.@NotNull Frame ping(@NotNull RawWebSocketClient client)
            throws IOException {
        RawWebSocketClient.Frame frame = frame(client);
        assertThat(frame.opcode()).as("a ping").isEqualTo(RawWebSocketClient.OPCODE_PING);
        return frame;
    }

    private static void answer(
            @NotNull RawWebSocketClient client, RawWebSocketClient.@NotNull Frame ping)
            throws IOException {
        client.send(RawWebSocketClient.OPCODE_PONG, ping.payload());
    }

    private static RawWebSocketClient.@NotNull Frame answerPingsUntilNotAPing(
            @NotNull RawWebSocketClient client) throws IOException {
        RawWebSocketClient.Frame frame = frame(client);
        while (frame.opcode() == RawWebSocketClient.OPCODE_PING) {
            answer(client, frame);
            frame = frame(client);
        }
        return frame;
    }

    /** Answers every ping for the given time; any other frame fails. Returns the number of pings. */
    private static int answerPingsFor(@NotNull RawWebSocketClient client, @NotNull Duration time)
            throws IOException {
        long start = System.nanoTime();
        int pings = 0;
        while (since(start).compareTo(time) < 0) {
            answer(client, ping(client));
            pings++;
        }
        return pings;
    }

    /** Sends a message and reads up to its echo, answering any ping on the way. */
    private static void assertEchoes(@NotNull RawWebSocketClient client) throws IOException {
        client.sendText("still-open");
        RawWebSocketClient.Frame frame = answerPingsUntilNotAPing(client);
        // The server's answer to a ping of the client is not what this looks for.
        while (frame.opcode() == RawWebSocketClient.OPCODE_PONG) {
            frame = answerPingsUntilNotAPing(client);
        }
        assertThat(frame.opcode()).isEqualTo(RawWebSocketClient.OPCODE_TEXT);
        assertThat(frame.text()).isEqualTo("\"echo:still-open\"");
    }

    /** No frame at all arrives for the given time. */
    private static void assertSilent(@NotNull RawWebSocketClient client, @NotNull Duration time)
            throws IOException {
        client.readTimeout(time);
        try {
            RawWebSocketClient.Frame frame = client.read();
            fail(
                    frame == null
                            ? "the connection ended"
                            : "an unexpected frame with opcode " + frame.opcode());
        } catch (SocketTimeoutException expected) {
            client.readTimeout(Duration.ofSeconds(WAIT_SECONDS));
        }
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

    /** Sends a message every 200 ms until {@code done} or until the connection takes no more. */
    private static void sendUntil(
            @NotNull CountDownLatch done, @NotNull RawWebSocketClient client) {
        try {
            while (!done.await(200, TimeUnit.MILLISECONDS)) {
                client.sendText("talk");
            }
        } catch (IOException failure) {
            // The connection has ended: the assertions on the close report it.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sendTraffic(
            @NotNull String traffic, @NotNull RawWebSocketClient client, @NotNull String address) {
        try {
            switch (traffic) {
                case "a ping of the client" ->
                        client.send(RawWebSocketClient.OPCODE_PING, new byte[0]);
                case "a pong of the client" ->
                        client.send(RawWebSocketClient.OPCODE_PONG, new byte[0]);
                case "a binary frame of the client" ->
                        client.send(RawWebSocketClient.OPCODE_BINARY, new byte[1]);
                case "a message of the server" -> KekropWeb.address(address).send("tick");
                default -> throw new IllegalArgumentException(traffic);
            }
        } catch (IOException failure) {
            // The connection has ended: the assertions on the close report it.
        }
    }

    private static @NotNull Duration since(long nanoTime) {
        return Duration.ofNanos(System.nanoTime() - nanoTime);
    }

    private static @NotNull String reasonOf(RawWebSocketClient.@NotNull Frame close) {
        return new String(close.payload(), 2, close.payload().length - 2, StandardCharsets.UTF_8);
    }

    private static double metric(@NotNull String name) {
        Matcher matcher =
                Pattern.compile("(?m)^" + name + "(?:\\{[^}]*})? (\\S+)$")
                        .matcher(KekropMetrics.scrape());
        return matcher.find() ? Double.parseDouble(matcher.group(1)) : 0.0;
    }

    private static void pause(@NotNull Duration time) {
        try {
            Thread.sleep(time);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private static void awaitLatch(@NotNull CountDownLatch latch) {
        try {
            if (!latch.await(60, TimeUnit.SECONDS)) {
                throw new IllegalStateException("The latch was not released in time.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }
}
