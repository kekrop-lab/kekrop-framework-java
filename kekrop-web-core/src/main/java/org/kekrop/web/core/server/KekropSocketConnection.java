package org.kekrop.web.core.server;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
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
 * with a plain functional callback that already closes over the live Jetty {@code Session}, so this
 * class (and its test suite) never needs a running server or a hand-written fake of a multi-method
 * Jetty interface.
 *
 * <p><b>No {@code Session}/{@code Room} type, and deliberately no identity-keyed registry either</b>:
 * there is only the address. One person is not one connection — two browser tabs are two connections —
 * so this class carries nothing beyond {@link #address()} and the ability to {@link #send(Object)} back
 * to itself; a "send to a user" mapping, if a consumer needs one, is theirs to keep.
 *
 * <p><b>Keyed attachment slot ({@code WEB-CORE-SOCKET-7}).</b> This connection's per-connection state
 * slot lives in the framework's own registry, never in the class a {@code @Socket} annotation marks. It
 * is keyed, not a single untyped value: {@link #attach(Object, Object)}/{@link #attachment(Object)} let
 * more than one writer coexist, each under its OWN key, without one silently overwriting another. A
 * generated dispatcher ({@code kekrop-web-handler}) is the writer of {@link #FRAMEWORK_BINDINGS_KEY} —
 * the connect-time bound path/query/header/cookie groups a socket class's {@code static} handler methods
 * need on every subsequent {@code @OnMessage}/{@code @OnClose} call, since the {@code @Socket} class
 * itself is never instantiated and carries no instance fields to close over — and the connection
 * listener writes {@link #FRAMEWORK_INTERCEPTOR_KEY} with the interceptor results accepted at connect
 * time. The two reserved keys are distinct, so neither write can overwrite the other. Reading an unknown
 * key returns {@code null}, never another writer's value. Both reserved keys are instances of a private,
 * uninstantiable marker type rather than a {@code String} or any other value a consumer could type by
 * coincidence: the marker's {@code equals}/{@code hashCode} are never overridden, so only that exact
 * singleton reference is ever equal to the key, and nothing outside this class can construct one.
 * Interceptors never call {@link #attach(Object, Object)} themselves — the slot is meant for the
 * framework's single writer per key, not for arbitrary writers racing over the same key.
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

    private final @NotNull String address;
    private final @NotNull Consumer<@NotNull Object> sender;
    private final @NotNull Map<@NotNull Object, @NotNull Object> attachments =
            new ConcurrentHashMap<>();

    KekropSocketConnection(@NotNull String address, @NotNull Consumer<@NotNull Object> sender) {
        this.address = Objects.requireNonNull(address, "address must not be null");
        this.sender = Objects.requireNonNull(sender, "sender must not be null");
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
     * org.kekrop.web.core.json.KekropJson} — the runtime primitive behind {@code @ToSender}. A send
     * failure is logged by the underlying transport and never thrown back into
     * a generated handler method, since the connection may already be gone by the time a send is
     * attempted and a handler has no recovery action to take beyond what the framework already does.
     *
     * @param body the value to serialize and send, never {@code null}
     * @throws NullPointerException if {@code body} is {@code null}
     */
    public void send(@NotNull Object body) {
        sender.accept(Objects.requireNonNull(body, "body must not be null"));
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
