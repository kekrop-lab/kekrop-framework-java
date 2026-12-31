package org.kekrop.web.core.server;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One accepted WebSocket connection, as a generated {@link KekropSocketHandler} sees it — the
 * socket half's counterpart to {@link KekropWebRequest}/{@link
 * KekropWebResponse}.
 *
 * <p><b>Deliberately holds no Jetty type at all, not even privately</b> — the identical discipline
 * {@code WEB-CORE-REQUEST-2} already states for {@link KekropWebRequest}/{@link
 * KekropWebResponse}: {@link SocketDispatchHandler} supplies this class's package-private constructor
 * with plain functional callbacks that already close over the live Jetty {@code Session}, so this
 * class (and its test suite) never needs a running server or a hand-written fake of a multi-method
 * Jetty interface.
 *
 * <p><b>No {@code Session}/{@code Room} type, and deliberately no identity-keyed registry either</b>:
 * the framework groups connections by {@link #address()} only. One person is not one connection, as
 * two browser tabs are two connections, so a "send to a user" mapping, if a consumer needs one, is
 * theirs to keep ({@code WEB-CORE-SOCKET-13}). The application may keep a connection and {@link
 * #send(Object)} on it or {@link #close(int, String)} it later, from any thread ({@code
 * WEB-SOCKET-17}).
 *
 * <p><b>Keyed attachment slot ({@code WEB-CORE-SOCKET-7}).</b> The state of one connection is held
 * here, since a {@code @Socket} class is never instantiated and so has no instance fields to hold
 * it ({@code WEB-SOCKET-12}). The slot is keyed, not a single untyped value: {@link #attach(Object,
 * Object)}/{@link #attachment(Object)} let more than one writer coexist, each under its OWN key,
 * without one silently overwriting another. A generated dispatcher ({@code kekrop-web-handler})
 * writes {@link #FRAMEWORK_BINDINGS_KEY}, the connect-time bound path/query/header/cookie groups
 * that later {@code @OnMessage}/{@code @OnClose} calls need, and the connection listener writes
 * {@link #FRAMEWORK_INTERCEPTOR_KEY}, the interceptor results accepted at connect time. Reading an
 * unknown key returns {@code null}, never another writer's value. Both reserved keys are instances
 * of a private, uninstantiable marker type rather than a {@code String} or any other value a
 * consumer could type by coincidence: the marker's {@code equals}/{@code hashCode} are never
 * overridden, so only that exact singleton reference is ever equal to the key, and nothing outside
 * this class can construct one. Interceptors never call {@link #attach(Object, Object)} themselves:
 * the slot has one framework writer per key ({@code WEB-CORE-SOCKET-9}).
 */
public final class KekropSocketConnection {

    /**
     * A private, uninstantiable marker type whose {@code equals}/{@code hashCode} are never
     * overridden — the only way to obtain a reference that {@link Object#equals(Object)} calls equal to
     * one of its instances is to already hold that exact reference; nothing outside this class can
     * construct one, and nothing inside it ever constructs more than the two singleton keys below.
     */
    private static final class ReservedKey {
        private ReservedKey() {}
    }

    /**
     * The framework's own reserved key for the connect-time bound path/query/header/cookie parameter
     * groups — see the class Javadoc's "Keyed attachment slot" paragraph for the guarantee
     * this constant exists to provide. Reserved for the generated dispatcher's own write; never for a
     * consumer's own state, and never shared with {@link #FRAMEWORK_INTERCEPTOR_KEY} — a distinct reserved
     * key for a distinct writer, on purpose.
     */
    public static final @NotNull Object FRAMEWORK_BINDINGS_KEY = new ReservedKey();

    /**
     * The framework's own reserved key for the interceptor results accepted at connect time (written by
     * the connection listener before {@code onOpen} runs) — the identical collision-immunity guarantee as {@link
     * #FRAMEWORK_BINDINGS_KEY}, under its OWN distinct singleton reference, so an interceptor write can
     * never silently overwrite the connect-time bindings {@link #FRAMEWORK_BINDINGS_KEY} carries, or be
     * overwritten by them. Never for a consumer's own state.
     */
    public static final @NotNull Object FRAMEWORK_INTERCEPTOR_KEY = new ReservedKey();

    /** RFC 6455 section 5.5: a control frame payload is 125 bytes, two of which are the status code. */
    private static final int MAX_REASON_BYTES = 123;

    /** The bit of {@link #sendGate} that marks a requested close; the other bits count sends. */
    private static final int CLOSE_REQUESTED = Integer.MIN_VALUE;

    private record CloseRequest(int statusCode, @NotNull String reason) {}

    private final @NotNull String address;
    private final @NotNull Consumer<@NotNull Object> sender;
    private final @NotNull Runnable closeStarted;
    private final @NotNull BiConsumer<@NotNull Integer, @NotNull String> closeFrameSender;
    private final @NotNull AtomicReference<@Nullable CloseRequest> closeRequest =
            new AtomicReference<>();

    // Orders sends against the close frame without holding a lock across the transport, which can
    // run an onClose callback (user code, free to send to other connections) on the sending thread.
    private final @NotNull AtomicInteger sendGate = new AtomicInteger();
    private final @NotNull Map<@NotNull Object, @NotNull Object> attachments =
            new ConcurrentHashMap<>();

    /** A connection with no transport to close: {@code close} only stops later sends. */
    KekropSocketConnection(@NotNull String address, @NotNull Consumer<@NotNull Object> sender) {
        this(address, sender, () -> {}, (statusCode, reason) -> {});
    }

    /**
     * @param address          the address the connection is open on
     * @param sender           writes one message to the transport without blocking
     * @param closeStarted     runs once, inside the first {@link #close(int, String)} call
     * @param closeFrameSender starts the closing handshake; runs once, after every send that was under
     *                         way at the close call has handed its message to the transport
     */
    KekropSocketConnection(
            @NotNull String address,
            @NotNull Consumer<@NotNull Object> sender,
            @NotNull Runnable closeStarted,
            @NotNull BiConsumer<@NotNull Integer, @NotNull String> closeFrameSender) {
        this.address = Objects.requireNonNull(address, "address must not be null");
        this.sender = Objects.requireNonNull(sender, "sender must not be null");
        this.closeStarted = Objects.requireNonNull(closeStarted, "closeStarted must not be null");
        this.closeFrameSender =
                Objects.requireNonNull(closeFrameSender, "closeFrameSender must not be null");
    }

    /**
     * The resolved, canonical address this connection is open on — see {@link
     * org.kekrop.web.core.route.SocketMatch.Matched#address()} for exactly what "resolved" means. Every
     * connection registered under the same address (e.g. every client connected to {@code "/game/42"})
     * shares this value.
     *
     * @return the connect address, never {@code null}
     */
    public @NotNull String address() {
        return address;
    }

    /**
     * Sends {@code body} to this one connection, serialized via {@link
     * org.kekrop.web.core.json.KekropJson} — the runtime primitive behind {@code @ToSender}. A
     * failure to transmit is logged and never thrown to the caller, since the connection may
     * already be gone by the time a send is attempted and the caller has no recovery action to take
     * ({@code WEB-CORE-SOCKET-15}). A body that cannot be serialized does fail in the caller,
     * before anything is sent. After {@link #close(int, String)} this does nothing, serialization
     * included.
     *
     * @param body the value to serialize and send, never {@code null}
     * @throws NullPointerException                              if {@code body} is {@code null}
     * @throws org.kekrop.web.core.json.KekropJsonWriteException if {@code body} cannot be
     *                                                           serialized
     */
    public void send(@NotNull Object body) {
        Objects.requireNonNull(body, "body must not be null");
        if (!enterSend()) {
            return;
        }
        try {
            sender.accept(body);
        } finally {
            // The last send to finish after a close request is the one that sends the close frame.
            if (sendGate.decrementAndGet() == CLOSE_REQUESTED) {
                sendCloseFrame();
            }
        }
    }

    /**
     * Closes this connection from the server: the client receives {@code statusCode} and {@code
     * reason} after every message sent before this call, unless the connection is cut off first.
     * Returns without waiting for the client and may be called from any thread. With accepted
     * arguments it does nothing on a connection that is already closing or has ended; arguments
     * that are not accepted are refused on every call. From this call on, {@link #send(Object)}
     * does nothing, no further client message reaches {@code onMessage}, and the connection is no
     * longer reached through its address. A connection that has not ended 10 seconds later is cut
     * off. {@code onClose} runs when the connection has ended, not at this call ({@code
     * WEB-CORE-SOCKET-18} to {@code WEB-CORE-SOCKET-27}).
     *
     * @param statusCode {@code 1000} or a code from {@code 3000} to {@code 4999}
     * @param reason     the close reason, possibly empty, at most 123 bytes in UTF-8
     * @throws IllegalArgumentException if the code or the reason length is not accepted
     * @throws NullPointerException     if {@code reason} is {@code null}
     */
    public void close(int statusCode, @NotNull String reason) {
        Objects.requireNonNull(reason, "reason must not be null");
        requireServerCloseCode(statusCode);
        int reasonBytes = reason.getBytes(StandardCharsets.UTF_8).length;
        if (reasonBytes > MAX_REASON_BYTES) {
            throw new IllegalArgumentException(
                    "A close reason must take at most "
                            + MAX_REASON_BYTES
                            + " bytes in UTF-8, got "
                            + reasonBytes
                            + ".");
        }
        if (!closeRequest.compareAndSet(null, new CloseRequest(statusCode, reason))) {
            return;
        }
        closeStarted.run();
        if (sendGate.getAndUpdate(gate -> gate | CLOSE_REQUESTED) == 0) {
            sendCloseFrame();
        }
    }

    /**
     * The one rule for the status codes a server close takes.
     *
     * @param statusCode the code to check
     * @throws IllegalArgumentException for any other code
     */
    static void requireServerCloseCode(int statusCode) {
        if (statusCode != 1000 && (statusCode < 3000 || statusCode > 4999)) {
            throw new IllegalArgumentException(
                    "A close code must be 1000 or from 3000 to 4999, got " + statusCode + ".");
        }
    }

    /** Whether {@link #close(int, String)} has been called with accepted arguments. */
    boolean closeRequested() {
        return closeRequest.get() != null;
    }

    private boolean enterSend() {
        // The request is checked too, so that a losing concurrent close call already refuses sends.
        if (closeRequested()) {
            return false;
        }
        int gate;
        do {
            gate = sendGate.get();
            if ((gate & CLOSE_REQUESTED) != 0) {
                return false;
            }
        } while (!sendGate.compareAndSet(gate, gate + 1));
        return true;
    }

    private void sendCloseFrame() {
        CloseRequest request = Objects.requireNonNull(closeRequest.get(), "no close was requested");
        closeFrameSender.accept(request.statusCode(), request.reason());
    }

    /**
     * Attaches (or clears) {@code value} under {@code key} in this connection's keyed attachment slot —
     * the connect-time state a generated {@link KekropSocketHandler} keeps for the connection's whole
     * lifetime (see the class Javadoc's "Keyed attachment slot" paragraph). Replaces whatever was
     * previously attached under this SAME key only; a value attached under a different key is untouched.
     * Never read or interpreted by this class itself.
     *
     * @param key   this write's own key, never {@code null} — {@link #FRAMEWORK_BINDINGS_KEY}/{@link
     *              #FRAMEWORK_INTERCEPTOR_KEY} for the framework's own writes, a consumer's own key
     *              otherwise
     * @param value the new attachment for {@code key}, or {@code null} to clear it
     * @throws NullPointerException if {@code key} is {@code null}
     */
    public void attach(@NotNull Object key, @Nullable Object value) {
        Objects.requireNonNull(key, "key must not be null");
        if (value == null) {
            attachments.remove(key);
        } else {
            attachments.put(key, value);
        }
    }

    /**
     * This connection's current attachment under {@code key}, or {@code null} if none was ever attached
     * under this same key — never another key's value.
     *
     * @param key the key to read, never {@code null}
     * @return the attachment under {@code key}, or {@code null}
     * @throws NullPointerException if {@code key} is {@code null}
     */
    public @Nullable Object attachment(@NotNull Object key) {
        Objects.requireNonNull(key, "key must not be null");
        return attachments.get(key);
    }
}
