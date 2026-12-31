package org.kekrop.it.web;

import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.OnClose;
import org.kekrop.web.OnOpen;
import org.kekrop.web.Socket;
import org.kekrop.web.ToSender;

/**
 * A {@link Socket @Socket} class with a keep-alive. It records every run of its {@code @OnClose} by user,
 * so each test uses its own user names.
 */
@Socket(value = "/keep-alive", pingIntervalSeconds = 1, pongTimeoutSeconds = 8, pongTimeoutCloseCode = 4123)
public final class KeepAliveSocket {

    private static final @NotNull Map<String, BlockingQueue<String>> ENDED = new ConcurrentHashMap<>();

    private KeepAliveSocket() {
    }

    @OnOpen
    @ToSender
    public static @NotNull SessionNotice opened(@Secured @NotNull String user) {
        return new SessionNotice("opened " + user);
    }

    @OnClose
    public static void closed(@Secured @NotNull String user) {
        ended(user).add(user);
    }

    static @NotNull BlockingQueue<String> ended(@NotNull String user) {
        return ENDED.computeIfAbsent(user, key -> new LinkedBlockingQueue<>());
    }
}
