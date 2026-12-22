package org.kekrop.web.core;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.DownloadFile;
import org.kekrop.web.core.route.HttpVerb;
import org.kekrop.web.core.route.RouteTable;
import org.kekrop.web.core.server.KekropWebHandler;
import org.kekrop.web.core.server.KekropWebResponse;
import org.kekrop.web.core.server.KekropWebRouteRegistrar;

/**
 * Test fixture, discovered via {@code META-INF/services}: one route whose handler blocks until a test
 * releases it, so {@link KekropWebModuleTest} can ask whether a handler thread is still running when
 * {@code stopping()} returns ({@code WEB-CORE-LIFECYCLE-7}).
 *
 * <p>Static state because the registrar is instantiated by {@code ServiceLoader}; the test calls
 * {@link #reset()} before use. Every wait is bounded, so a regression fails the test instead of hanging it.
 */
public final class BlockingRouteRegistrar implements KekropWebRouteRegistrar {

    public static final @NotNull String BLOCKING_PATH = "/blocking-handler";

    /** Upper bound for the handler's own wait, so an unreleased handler cannot outlive the test run. */
    private static final long HANDLER_WAIT_SECONDS = 30;

    public static final @NotNull AtomicReference<CountDownLatch> ENTERED = new AtomicReference<>();
    public static final @NotNull AtomicReference<CountDownLatch> RELEASE = new AtomicReference<>();
    public static final @NotNull AtomicReference<Thread> HANDLER_THREAD = new AtomicReference<>();

    /** Set in the handler's {@code finally}: the handler body has completely run. */
    public static volatile boolean handlerFinished;

    /** Prepares fresh latches and clears the markers of an earlier use. */
    public static void reset() {
        ENTERED.set(new CountDownLatch(1));
        RELEASE.set(new CountDownLatch(1));
        HANDLER_THREAD.set(null);
        handlerFinished = false;
    }

    @Override
    public void register(@NotNull RouteTable.Builder<KekropWebHandler> routes) {
        routes.route(BLOCKING_PATH, HttpVerb.GET, (request, response) -> block(response));
    }

    /**
     * Blocks inside a download's body stream, i.e. inside the handler's own {@code writeDownload} call,
     * and fails that stream with an {@link IOException} when the server aborts the request. The stream
     * failure matters beyond the thread check: it is what makes the dispatcher complete the request, so the
     * JVM-wide in-flight gauge other tests in this module read is decremented again.
     */
    private static void block(@NotNull KekropWebResponse response) {
        CountDownLatch entered = ENTERED.get();
        CountDownLatch release = RELEASE.get();
        if (entered == null || release == null) {
            return; // not armed by a test: answer immediately
        }
        HANDLER_THREAD.set(Thread.currentThread());
        InputStream blocking =
                new InputStream() {
                    @Override
                    public int read() throws IOException {
                        entered.countDown();
                        try {
                            if (!release.await(HANDLER_WAIT_SECONDS, TimeUnit.SECONDS)) {
                                throw new IOException(
                                        "handler was never released within "
                                                + HANDLER_WAIT_SECONDS
                                                + "s");
                            }
                        } catch (InterruptedException aborted) {
                            Thread.currentThread().interrupt();
                            throw new IOException(
                                    "request aborted while the handler was blocked", aborted);
                        }
                        return -1;
                    }
                };
        try {
            response.writeDownload(
                    DownloadFile.of("blocking.bin", "application/octet-stream", -1, blocking));
        } finally {
            handlerFinished = true;
        }
    }
}
