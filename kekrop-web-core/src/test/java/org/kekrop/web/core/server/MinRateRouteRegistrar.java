package org.kekrop.web.core.server;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.TimeoutException;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.DownloadFile;
import org.kekrop.web.core.route.HttpVerb;
import org.kekrop.web.core.route.RouteTable;

/**
 * Test fixture, discovered via {@code META-INF/services}, for {@link MinRequestDataRateEndToEndTest}: a route
 * whose handler commits its response and then keeps reading the request body, and two routes whose handlers
 * fail with a timeout of their own (an {@link IOException} / {@link UncheckedIOException} caused by a
 * {@link TimeoutException}) without reading the body.
 */
public final class MinRateRouteRegistrar implements KekropWebRouteRegistrar {

    /** Streams the request body back as a download: the response is committed while the body is still read. */
    public static final @NotNull String COMMIT_THEN_READ_BODY_PATH =
            "/min-rate-commit-then-read-body";

    /** Throws an {@link IOException} whose cause is a {@link TimeoutException}, as a downstream call timeout would. */
    public static final @NotNull String DOWNSTREAM_TIMEOUT_PATH = "/min-rate-downstream-timeout";

    /** The same, wrapped in an {@link UncheckedIOException}. */
    public static final @NotNull String DOWNSTREAM_TIMEOUT_UNCHECKED_PATH =
            "/min-rate-downstream-timeout-unchecked";

    @Override
    public void register(@NotNull RouteTable.Builder<KekropWebHandler> routes) {
        routes.route(
                COMMIT_THEN_READ_BODY_PATH,
                HttpVerb.POST,
                (request, response) -> {
                    // Streams the request body straight back: the response is committed with the
                    // first byte received,
                    // and the body read goes on (and can be cut off by the rate check) while it is
                    // committed.
                    response.status(200);
                    response.writeDownload(
                            DownloadFile.of(
                                    "echo.bin", "application/octet-stream", -1, request.body()));
                });
        routes.route(
                DOWNSTREAM_TIMEOUT_PATH,
                HttpVerb.POST,
                (request, response) -> {
                    throw new IOException(
                            "downstream call timed out", new TimeoutException("downstream"));
                });
        routes.route(
                DOWNSTREAM_TIMEOUT_UNCHECKED_PATH,
                HttpVerb.POST,
                (request, response) -> {
                    throw new UncheckedIOException(
                            new IOException(
                                    "downstream call timed out",
                                    new TimeoutException("downstream")));
                });
    }
}
