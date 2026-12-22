package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.ClientIp;
import org.kekrop.web.OnOpen;
import org.kekrop.web.Socket;
import org.kekrop.web.ToSender;

/**
 * The WebSocket connect-time oracle for the trusted-proxy client-address resolution (scenario 5): a
 * single {@code @OnOpen @ToSender} callback binding {@code @ClientIp}, proving a
 * REAL generated socket dispatcher's connect-time parameter sees the SAME resolved address the HTTP
 * half ({@link ClientAddressController}) does. Kept in its own {@code @Socket} class, separate from
 * {@link GameSocket}, so this Task's addition touches no address another {@code *IT} in this sandbox
 * already exercises.
 */
@Socket("/client-address-socket")
public final class ClientAddressSocket {

    private ClientAddressSocket() {
    }

    /**
     * {@code @OnOpen @ToSender}: welcomes the connecting client with the {@code @ClientIp}-resolved
     * address, read back exactly like {@link ClientAddressController#address}'s own response — the
     * proof that the connect-time binding mechanism resolves the same value the HTTP half does.
     */
    @OnOpen
    @ToSender
    public static @NotNull ClientAddressResult welcome(@ClientIp @NotNull String remoteAddress) {
        return new ClientAddressResult(remoteAddress);
    }
}
