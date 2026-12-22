package org.kekrop.web.core.server;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.route.HttpVerb;
import org.kekrop.web.core.route.RouteTable;

/**
 * Test fixture, discovered via {@code META-INF/services}: two routes whose handlers block on a latch and
 * leave the blocking wait only when the server aborts the request ({@code WEB-CORE-SERVER-11}) - the handler
 * of {@link #RETURNING_PATH} then returns normally without writing anything, the handler of
 * {@link #THROWING_PATH} throws. Used by {@link AbortedRequestInFlightGaugeTest}
 * ({@code WEB-CORE-METRICS-4}).
 *
 * <p>Static state because the registrar is instantiated by {@code ServiceLoader}; a test calls
 * {@link #reset()} before use. Every wait is bounded, so a regression fails a test instead of hanging it.
 */
public final class AbortedHandlerRouteRegistrar implements KekropWebRouteRegistrar {

    public static final @NotNull String RETURNING_PATH = "/aborted-handler-returns";
    public static final @NotNull String THROWING_PATH = "/aborted-handler-throws";

    /**
     * A route whose handler returns normally after starting a response write far larger than the socket
     * buffers can take, so against a client that never reads, the write is still pending when {@code handle}
     * has returned.
     */
    public static final @NotNull String PENDING_WRITE_PATH = "/aborted-write-pending";

    /** Counted down by the {@link #PENDING_WRITE_PATH} handler once it has started its write and is about to return. */
    public static final @NotNull AtomicReference<CountDownLatch> WRITE_STARTED =
            new AtomicReference<>();

    /** Upper bound for the handler's own wait, so an unreleased handler cannot outlive the test run. */
    private static final long HANDLER_WAIT_SECONDS = 30;

    public static final @NotNull AtomicReference<CountDownLatch> ENTERED = new AtomicReference<>();
    public static final @NotNull AtomicReference<CountDownLatch> RELEASE = new AtomicReference<>();

    /** Prepares fresh latches and arms the routes. */
    public static void reset() {
        ENTERED.set(new CountDownLatch(1));
        RELEASE.set(new CountDownLatch(1));
        WRITE_STARTED.set(new CountDownLatch(1));
    }

    /** Releases a handler still waiting and disarms the routes. */
    public static void disarm() {
        CountDownLatch release = RELEASE.getAndSet(null);
        if (release != null) {
            release.countDown();
        }
        ENTERED.set(null);
        WRITE_STARTED.set(null);
    }

    @Override
    public void register(@NotNull RouteTable.Builder<KekropWebHandler> routes) {
        routes.route(RETURNING_PATH, HttpVerb.GET, (request, response) -> blockUntilAborted(false));
        routes.route(
                PENDING_WRITE_PATH,
                HttpVerb.GET,
                (request, response) -> {
                    CountDownLatch started = WRITE_STARTED.get();
                    if (started == null) {
                        return; // not armed by a test: answer immediately
                    }
                    response.writeRawJson(new byte[64 * 1024 * 1024]);
                    started.countDown();
                });
        routes.route(THROWING_PATH, HttpVerb.GET, (request, response) -> blockUntilAborted(true));
    }

    private static void blockUntilAborted(boolean throwAfterwards) {
        CountDownLatch entered = ENTERED.get();
        CountDownLatch release = RELEASE.get();
        if (entered == null || release == null) {
            return; // not armed by a test: answer immediately
        }
        entered.countDown();
        try {
            if (!release.await(HANDLER_WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException(
                        "handler was never released within " + HANDLER_WAIT_SECONDS + "s");
            }
        } catch (InterruptedException aborted) {
            // the server's abort interrupts the handler thread; the handler leaves its wait either
            // way
        }
        if (throwAfterwards) {
            throw new IllegalStateException("handler failed after the request was aborted");
        }
    }
}
