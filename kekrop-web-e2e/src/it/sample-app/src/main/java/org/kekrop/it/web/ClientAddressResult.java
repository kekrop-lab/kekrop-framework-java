package org.kekrop.it.web;

import org.jetbrains.annotations.NotNull;

/**
 * The response body of {@link ClientAddressController}'s HTTP route and {@link ClientAddressSocket}'s
 * {@code @OnOpen @ToSender} callback: the single {@code @ClientIp}-bound value a generated
 * dispatcher/socket dispatcher handed the handler, over the real socket-peer address (default
 * configuration) or the trusted-proxy-resolved one — the identical shape read back over both HTTP and
 * WebSocket so one client-side assertion helper serves both.
 */
public record ClientAddressResult(@NotNull String remoteAddress) {
}
