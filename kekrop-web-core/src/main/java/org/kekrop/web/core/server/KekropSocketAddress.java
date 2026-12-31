package org.kekrop.web.core.server;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A handle to every connection currently open on one socket address — returned by {@link
 * KekropWeb#address(String)}, the single mechanism behind both {@code @ToAddress} and unsolicited
 * sending: an event born outside any message (an HTTP request, a timer, an admin action) is an explicit
 * service call, not a parameter, e.g. {@code KekropWeb.address("/game/" + cid).send(event)}. A
 * connection the server has closed is no longer part of the address, even before it has ended
 * ({@code WEB-CORE-SOCKET-22}).
 *
 * <p>Deliberately a thin, immediate handle rather than a stored reference: {@link #send(Object)} always
 * reads the CURRENT connection set at call time — see {@link SocketConnectionRegistry#connectionsAt}. A
 * connection that connects or disconnects between obtaining this handle and calling {@link
 * #send(Object)} is included or excluded accordingly, never a stale snapshot from whenever {@link
 * KekropWeb#address(String)} was called.
 */
public final class KekropSocketAddress {

    private final @NotNull String address;
    private final @NotNull SocketConnectionRegistry registry;

    KekropSocketAddress(@NotNull String address, @NotNull SocketConnectionRegistry registry) {
        this.address = Objects.requireNonNull(address, "address must not be null");
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
    }

    /**
     * The resolved, canonical address this handle sends to — see {@link
     * org.kekrop.web.core.route.SocketAddressTable#canonicalAddress(String)} for exactly what
     * "resolved" means.
     *
     * @return the address, never {@code null}
     */
    public @NotNull String address() {
        return address;
    }

    /**
     * Sends {@code body} to every connection currently open on this address, each serialized via {@link
     * org.kekrop.web.core.json.KekropJson} independently (a failure to transmit to one connection
     * is logged and never stops the broadcast from reaching the others; a body that cannot be
     * serialized fails in the caller instead). Sending to an address with no open connections is a
     * no-op, never a failure — there is nobody to fail to reach.
     *
     * @param body the value to serialize and send, never {@code null}
     * @throws NullPointerException                              if {@code body} is {@code null}
     * @throws org.kekrop.web.core.json.KekropJsonWriteException if {@code body} cannot be
     *                                                           serialized and the address has a
     *                                                           connection
     */
    public void send(@NotNull Object body) {
        Objects.requireNonNull(body, "body must not be null");
        for (KekropSocketConnection connection : registry.connectionsAt(address)) {
            connection.send(body);
        }
    }
}
