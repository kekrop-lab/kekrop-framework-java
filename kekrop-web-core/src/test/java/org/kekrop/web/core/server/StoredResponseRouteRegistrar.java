package org.kekrop.web.core.server;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.route.HttpVerb;
import org.kekrop.web.core.route.RouteTable;

/**
 * Test fixture, discovered via {@code META-INF/services}, for {@link StoredResponseEndToEndTest} and
 * {@link RequestTargetEndToEndTest}: routes that answer with {@code writeStored} and a route that reports
 * the {@code target()} of its request.
 */
public final class StoredResponseRouteRegistrar implements KekropWebRouteRegistrar {

    static final @NotNull String STORED_PATH = "/stored-probe";
    static final @NotNull String STORED_EMPTY_PATH = "/stored-empty-probe";
    static final @NotNull String STORED_TWICE_PATH = "/stored-twice-probe";
    static final @NotNull String TARGET_PATH = "/target-probe/{rest}";

    /** What the second {@code writeStored} of {@link #STORED_TWICE_PATH} threw, read after the request. */
    static final @NotNull AtomicReference<Throwable> SECOND_WRITE_FAILURE = new AtomicReference<>();

    /**
     * Counted down by the handler after its second {@code writeStored} returned or threw. The first write
     * already sends the response, so the client can finish before the handler thread reaches the second
     * call; a test awaits this latch, never the response, before it reads {@link #SECOND_WRITE_FAILURE}.
     */
    static final @NotNull AtomicReference<CountDownLatch> SECOND_WRITE_DONE =
            new AtomicReference<>(new CountDownLatch(1));

    @Override
    public void register(@NotNull RouteTable.Builder<KekropWebHandler> routes) {
        routes.route(
                STORED_PATH,
                HttpVerb.GET,
                (request, response) -> {
                    Map<String, List<String>> headers = new LinkedHashMap<>();
                    headers.put("X-Multi", List.of("first", "second", "third"));
                    headers.put("Content-Type", List.of("application/json"));
                    headers.put("ETag", List.of("\"v1\""));
                    headers.put("Location", List.of("/orders/7"));
                    response.writeStored(201, headers, "{\"id\":7,\"name\":\"Zoë\"}");
                });
        routes.route(
                STORED_EMPTY_PATH,
                HttpVerb.GET,
                (request, response) ->
                        response.writeStored(204, Map.of("X-Only", List.of("1")), null));
        routes.route(
                STORED_TWICE_PATH,
                HttpVerb.GET,
                (request, response) -> {
                    response.writeStored(200, Map.of(), "{}");
                    try {
                        response.writeStored(200, Map.of(), "{}");
                    } catch (RuntimeException e) {
                        SECOND_WRITE_FAILURE.set(e);
                    } finally {
                        SECOND_WRITE_DONE.get().countDown();
                    }
                });
        routes.route(
                TARGET_PATH,
                HttpVerb.GET,
                (request, response) -> response.writeJson(Map.of("target", request.target())));
    }
}
