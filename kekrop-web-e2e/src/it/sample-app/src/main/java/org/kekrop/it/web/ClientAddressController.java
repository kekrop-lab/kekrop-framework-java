package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;
import org.kekrop.web.ClientIp;
import org.kekrop.web.Get;
import org.kekrop.web.Route;

/**
 * The real-HTTP oracle for the trusted-proxy client-address resolution: a single
 * route binding {@code @ClientIp}, proving the resolved value a REAL {@code kekrop-maven-plugin}-generated
 * dispatcher hands the handler — the socket peer by default, the trusted-proxy-resolved address once
 * {@code web.trusted-proxies} is configured (the one thing {@code kekrop-web-core}'s own unit-level
 * {@code TrustedProxyResolverTest}/{@code TrustedProxyHeaderCombiningEndToEndTest} cannot prove, since
 * neither exercises generated codegen). Kept in its own controller so this Task's addition touches no
 * route another {@code *IT} in this sandbox already exercises.
 */
@Route("/client-address")
public final class ClientAddressController {

    private ClientAddressController() {
    }

    /** {@code GET /client-address}: the whole route, one {@code @ClientIp}-bound parameter, JSON out. */
    @Get
    public static @NotNull ClientAddressResult address(@ClientIp @NotNull String remoteAddress) {
        return new ClientAddressResult(remoteAddress);
    }
}
