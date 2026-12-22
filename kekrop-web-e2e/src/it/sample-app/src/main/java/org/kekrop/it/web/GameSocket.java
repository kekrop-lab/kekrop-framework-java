package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.OnClose;
import org.kekrop.web.OnMessage;
import org.kekrop.web.OnOpen;
import org.kekrop.web.Socket;
import org.kekrop.web.ToAddress;
import org.kekrop.web.ToSender;

/**
 * The WebSocket oracle: a real client
 * connects to a {@link Socket @Socket}-templated address, is authenticated by the SAME
 * {@link SecuredInterceptor} the HTTP half already exercises (proving the connect-time interceptor
 * mechanism is uniform across both halves), dispatches a message by its own {@code type} label, and
 * receives both a direct ({@code @ToSender}) and a broadcast ({@code @ToAddress}) reply.
 *
 * <p>Every handler method is {@code static}: a {@code @Socket} class is never instantiated, exactly
 * like an HTTP controller.
 */
@Socket("/game/{id}")
public final class GameSocket {

    private GameSocket() {
    }

    /**
     * {@code @OnOpen @ToSender}: welcomes the connecting client with the connect-time path binding and
     * the identity {@link SecuredInterceptor} produced for THIS handshake — a refused handshake (a
     * missing/malformed {@code Authorization} header) never reaches here at all (refused before the
     * handshake completes, answered as an HTTP status on the upgrade request
     * itself).
     */
    @OnOpen
    @ToSender
    public static @NotNull GameWelcome welcome(@NotNull IdPath id, @Secured @NotNull String player) {
        return new GameWelcome(id.id(), player);
    }

    /**
     * {@code @OnOpen @ToAddress}: announces the new connection to everyone open on this address,
     * including the connection that just opened (already registered by the time {@code @OnOpen}
     * runs) — proving the fixed {@code @ToSender}-then-{@code @ToAddress} ordering within one event.
     */
    @OnOpen
    @ToAddress
    public static @NotNull GameJoined announceJoin(@NotNull IdPath id) {
        return new GameJoined(id.id());
    }

    /**
     * {@code @OnMessage("whoami") @ToSender}: a plain WebSocket message carries no headers of its own,
     * so the returned {@link GameIdentity#player()} can only equal {@link GameWelcome#player()} if
     * {@link SecuredInterceptor}'s connect-time result is being read back from the connection, never
     * re-run per message.
     */
    @OnMessage("whoami")
    @ToSender
    public static @NotNull GameIdentity identify(@Secured @NotNull String player) {
        return new GameIdentity(player);
    }

    /**
     * {@code @OnMessage("chat") @ToAddress}: broadcasts to every connection open on this address — the
     * address-isolation oracle, since a connection on a different address must never observe it.
     */
    @OnMessage("chat")
    @ToAddress
    public static @NotNull GameChat chat(@NotNull IdPath id, @NotNull ChatMessage message) {
        return new GameChat(id.id(), message.text());
    }

    /**
     * {@code @OnClose @ToAddress}: broadcasts a departure notice once this connection has ALREADY been
     * removed from the address registry ({@code KekropSocketHandler#onClose}'s own guarantee) — the
     * closing connection itself never observes this message.
     */
    @OnClose
    @ToAddress
    public static @NotNull GameLeft leave(@NotNull IdPath id) {
        return new GameLeft(id.id());
    }
}
