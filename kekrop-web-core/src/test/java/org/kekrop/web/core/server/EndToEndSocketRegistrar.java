package org.kekrop.web.core.server;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.web.core.problem.ProblemDetails;
import org.kekrop.web.core.route.SocketAddressTable;

/**
 * Test fixture, discovered via {@code META-INF/services} (see the resource next to this file) — stands
 * in for a {@code kekrop-web-handler}-generated {@code @Socket} dispatcher so
 * {@link KekropSocketEndToEndTest} can exercise the real Jetty socket adapter (handshake, connection
 * registry, {@code KekropWeb.address(...)} broadcast, guaranteed-once cleanup) without that generator
 * existing — the socket-half mirror of {@link EndToEndRouteRegistrar}.
 */
public final class EndToEndSocketRegistrar implements KekropSocketRouteRegistrar {

    static final @NotNull String ECHO_ADDRESS_PATTERN = "/echo/{room}";

    /** The close code of every keep-alive below. */
    static final int KEEP_ALIVE_CLOSE_CODE = 4008;

    /** A ping every second, three seconds to answer it. */
    static final @NotNull String ALIVE_PREFIX = "/alive/";

    /** A ping every three seconds, three seconds to answer it. */
    static final @NotNull String ALIVE_SLOW_PREFIX = "/alive-slow/";

    /** A ping every second, a minute to answer it: a ping stays unanswered for a whole test. */
    static final @NotNull String ALIVE_PATIENT_PREFIX = "/alive-patient/";

    /** A ping after a minute: no ping within a test. */
    static final @NotNull String ALIVE_LONG_PREFIX = "/alive-long/";

    /** {@code keepAlive()} throws an exception. */
    static final @NotNull String BROKEN_EXCEPTION_ADDRESS = "/broken-keep-alive/exception";

    /** {@code keepAlive()} throws a {@code LinkageError}. */
    static final @NotNull String BROKEN_LINKAGE_ADDRESS = "/broken-keep-alive/linkage";

    /** {@code onConnect} refuses with {@code 401} and {@code keepAlive()} would throw. */
    static final @NotNull String BROKEN_REFUSED_ADDRESS = "/broken-keep-alive/refused";

    /** How often {@code onOpen} of the three handlers above ran. */
    static final @NotNull AtomicInteger BROKEN_OPENS = new AtomicInteger();

    /**
     * Keyed by the RESOLVED address (never the pattern) a test registers a counter under before
     * connecting — {@link EchoSocketHandler#onClose} increments it, letting a test observe not merely
     * THAT {@code @OnClose} ran, from outside, without any other way to see into a private Jetty
     * callback, but exactly HOW MANY TIMES: a {@code CountDownLatch} only proves "at least once" (a
     * second call decrements nothing observable once the count already reached zero), which would let a
     * double-invocation defect — precisely what the listener's own one-shot latch exists to prevent —
     * sail through unnoticed. A test that never registers a counter for its own address is unaffected:
     * {@link EchoSocketHandler#onClose} is then a no-op lookup miss.
     */
    static final @NotNull Map<String, AtomicInteger> CLOSE_COUNTS = new ConcurrentHashMap<>();

    /**
     * Keyed by the resolved address, like {@link #CLOSE_COUNTS}: what a test registers before it connects
     * to reach the connection object and to see, or take part in, its callbacks.
     */
    static final @NotNull Map<String, Probe> PROBES = new ConcurrentHashMap<>();

    /** The observations of, and the hooks into, the connections of one address. */
    static final class Probe {

        /** The first connection opened on the address, completed after {@code onOpen} has finished. */
        final @NotNull CompletableFuture<KekropSocketConnection> opened = new CompletableFuture<>();

        /** Every text passed to {@code onMessage}. */
        final @NotNull List<String> received = new CopyOnWriteArrayList<>();

        final @NotNull AtomicInteger closes = new AtomicInteger();

        /** Released by the first {@code onClose}. */
        final @NotNull CountDownLatch closed = new CountDownLatch(1);

        volatile @NotNull Consumer<KekropSocketConnection> onOpen = connection -> {};
        volatile @NotNull BiConsumer<KekropSocketConnection, String> onMessage =
                (connection, message) -> {};
        volatile @NotNull Runnable onClose = () -> {};
    }

    @Override
    public void register(@NotNull SocketAddressTable.Builder<KekropSocketHandler> sockets) {
        sockets.address(ECHO_ADDRESS_PATTERN, new EchoSocketHandler(null));
        keepAlive(sockets, ALIVE_PREFIX, 1, 3);
        keepAlive(sockets, ALIVE_SLOW_PREFIX, 3, 3);
        keepAlive(sockets, ALIVE_PATIENT_PREFIX, 1, 60);
        keepAlive(sockets, ALIVE_LONG_PREFIX, 60, 60);
        sockets.address(
                BROKEN_EXCEPTION_ADDRESS,
                new BrokenKeepAliveHandler(
                        false,
                        () -> {
                            throw new IllegalStateException("keep-alive-boom");
                        }));
        sockets.address(
                BROKEN_LINKAGE_ADDRESS,
                new BrokenKeepAliveHandler(
                        false,
                        () -> {
                            throw new NoSuchMethodError("keep-alive-linkage");
                        }));
        sockets.address(
                BROKEN_REFUSED_ADDRESS,
                new BrokenKeepAliveHandler(
                        true,
                        () -> {
                            throw new IllegalStateException("must not be read");
                        }));
    }

    private record BrokenKeepAliveHandler(boolean refuses, @NotNull Runnable failure)
            implements KekropSocketHandler {

        @Override
        public @NotNull SocketConnectOutcome onConnect(@NotNull KekropWebRequest request) {
            return refuses
                    ? new SocketConnectOutcome.Refused(
                            ProblemDetails.of(401, "Unauthorized", "No token.", "UNAUTHORIZED"))
                    : SocketConnectOutcome.Accepted.withNoInterceptorValues();
        }

        @Override
        public @Nullable KekropSocketKeepAlive keepAlive() {
            failure.run();
            return null;
        }

        @Override
        public void onOpen(
                @NotNull KekropSocketConnection connection, @NotNull KekropWebRequest request) {
            BROKEN_OPENS.incrementAndGet();
        }

        @Override
        public void onMessage(
                @NotNull KekropSocketConnection connection, @NotNull String message) {}

        @Override
        public void onClose(@NotNull KekropSocketConnection connection) {}
    }

    private static void keepAlive(
            SocketAddressTable.@NotNull Builder<KekropSocketHandler> sockets,
            @NotNull String prefix,
            int intervalSeconds,
            int pongTimeoutSeconds) {
        KekropSocketKeepAlive keepAlive =
                new KekropSocketKeepAlive(
                        intervalSeconds, pongTimeoutSeconds, KEEP_ALIVE_CLOSE_CODE);
        sockets.address(prefix + "{room}", new EchoSocketHandler(keepAlive));
    }

    /**
     * {@code @OnOpen} sends a welcome naming the bound {@code room} path variable, proving the connect
     * request's path-variable binding actually reaches a handler; {@code @OnMessage} echoes the raw
     * inbound text back to the sender, proving message dispatch and {@link KekropSocketConnection#send}
     * both work; {@code @OnClose} increments whichever counter (if any) {@link #CLOSE_COUNTS} holds for
     * this connection's own address.
     */
    private static final class EchoSocketHandler implements KekropSocketHandler {

        private final @Nullable KekropSocketKeepAlive keepAlive;

        private EchoSocketHandler(@Nullable KekropSocketKeepAlive keepAlive) {
            this.keepAlive = keepAlive;
        }

        @Override
        public @Nullable KekropSocketKeepAlive keepAlive() {
            return keepAlive;
        }

        @Override
        public void onOpen(
                @NotNull KekropSocketConnection connection, @NotNull KekropWebRequest request) {
            connection.send("welcome:" + request.pathVariables().get("room"));
            Probe probe = PROBES.get(connection.address());
            if (probe != null) {
                probe.onOpen.accept(connection);
                probe.opened.complete(connection);
            }
        }

        @Override
        public void onMessage(@NotNull KekropSocketConnection connection, @NotNull String message) {
            Probe probe = PROBES.get(connection.address());
            if (probe != null) {
                probe.received.add(message);
                probe.onMessage.accept(connection, message);
            }
            connection.send("echo:" + message);
        }

        @Override
        public void onClose(@NotNull KekropSocketConnection connection) {
            AtomicInteger count = CLOSE_COUNTS.get(connection.address());
            if (count != null) {
                count.incrementAndGet();
            }
            Probe probe = PROBES.get(connection.address());
            if (probe != null) {
                probe.closes.incrementAndGet();
                probe.onClose.run();
                probe.closed.countDown();
            }
        }
    }
}
