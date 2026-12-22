package org.kekrop.web.core.server;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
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

    @Override
    public void register(@NotNull SocketAddressTable.Builder<KekropSocketHandler> sockets) {
        sockets.address(ECHO_ADDRESS_PATTERN, new EchoSocketHandler());
    }

    /**
     * {@code @OnOpen} sends a welcome naming the bound {@code room} path variable, proving the connect
     * request's path-variable binding actually reaches a handler; {@code @OnMessage} echoes the raw
     * inbound text back to the sender, proving message dispatch and {@link KekropSocketConnection#send}
     * both work; {@code @OnClose} increments whichever counter (if any) {@link #CLOSE_COUNTS} holds for
     * this connection's own address.
     */
    private static final class EchoSocketHandler implements KekropSocketHandler {

        @Override
        public void onOpen(
                @NotNull KekropSocketConnection connection, @NotNull KekropWebRequest request) {
            connection.send("welcome:" + request.pathVariables().get("room"));
        }

        @Override
        public void onMessage(@NotNull KekropSocketConnection connection, @NotNull String message) {
            connection.send("echo:" + message);
        }

        @Override
        public void onClose(@NotNull KekropSocketConnection connection) {
            AtomicInteger count = CLOSE_COUNTS.get(connection.address());
            if (count != null) {
                count.incrementAndGet();
            }
        }
    }
}
