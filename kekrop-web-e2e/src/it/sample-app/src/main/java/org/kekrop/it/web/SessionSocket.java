package org.kekrop.it.web;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.OnClose;
import org.kekrop.web.OnMessage;
import org.kekrop.web.OnOpen;
import org.kekrop.web.Socket;
import org.kekrop.web.ToAddress;
import org.kekrop.web.ToSender;
import org.kekrop.web.core.server.KekropSocketConnection;

/**
 * A {@link Socket @Socket} class that keeps its connections by user, to send to them and close them from
 * elsewhere. The collections are static and shared by every server of the test JVM, so each test uses its
 * own user names.
 */
@Socket("/session")
public final class SessionSocket {

    private static final @NotNull Map<String, Set<KekropSocketConnection>> OPEN = new ConcurrentHashMap<>();
    private static final @NotNull Map<String, BlockingQueue<SessionEnded>> ENDED = new ConcurrentHashMap<>();

    private SessionSocket() {
    }

    @OnOpen
    @ToSender
    public static @NotNull SessionNotice opened(@Secured @NotNull String user,
                                                @NotNull KekropSocketConnection connection) {
        OPEN.compute(user, (key, connections) -> {
            Set<KekropSocketConnection> all = connections == null ? ConcurrentHashMap.newKeySet() : connections;
            all.add(connection);
            return all;
        });
        return new SessionNotice("opened " + user);
    }

    /** Closes its own connection and still returns a value for the sender. */
    @OnMessage("logout")
    @ToSender
    public static @NotNull SessionNotice logout(@NotNull KekropSocketConnection connection) {
        connection.close(4000, "Logged out");
        return new SessionNotice("never delivered");
    }

    /** Closes its own connection and returns a value for everyone on the address. */
    @OnMessage("farewell")
    @ToAddress
    public static @NotNull SessionNotice farewell(@NotNull KekropSocketConnection connection,
                                                  @Secured @NotNull String user) {
        connection.close(4000, "Farewell");
        return new SessionNotice(user + " left");
    }

    @OnClose
    public static void closed(@Secured @NotNull String user, @NotNull KekropSocketConnection connection) {
        boolean[] removed = new boolean[1];
        OPEN.computeIfPresent(user, (key, connections) -> {
            removed[0] = connections.remove(connection);
            return connections.isEmpty() ? null : connections;
        });
        String failure = null;
        try {
            connection.close(4999, "Ignored");
            connection.send(new SessionNotice("after the end"));
        } catch (RuntimeException e) {
            failure = e.toString();
        }
        ended(user).add(new SessionEnded(removed[0], failure));
    }

    static void signOut(@NotNull String user) {
        OPEN.getOrDefault(user, Set.of()).forEach(connection -> connection.close(4401, "Session expired"));
    }

    static void notify(@NotNull String user, @NotNull SessionNotice notice) {
        OPEN.getOrDefault(user, Set.of()).forEach(connection -> connection.send(notice));
    }

    static int openCount(@NotNull String user) {
        return OPEN.getOrDefault(user, Set.of()).size();
    }

    static @NotNull BlockingQueue<SessionEnded> ended(@NotNull String user) {
        return ENDED.computeIfAbsent(user, key -> new LinkedBlockingQueue<>());
    }
}
