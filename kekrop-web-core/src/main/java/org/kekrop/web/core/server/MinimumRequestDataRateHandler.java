package org.kekrop.web.core.server;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.eclipse.jetty.io.Content;
import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;
import org.eclipse.jetty.util.Callback;
import org.eclipse.jetty.util.NanoTime;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.multipart.KekropBodyRateTooLowException;

/**
 * Enforces the minimum request body data rate ({@code WEB-CORE-BODY-6}): a request body read whose average
 * rate falls below {@code minimumBytesPerSecond} is failed with a {@link KekropBodyRateTooLowException}, which
 * {@link RequestDispatchHandler} answers with a {@code 408}.
 *
 * <p>The rate is measured from the first demand for body content and judged only after
 * {@value #GRACE_MILLIS} ms of reading, so only a read that stays slow is cut ({@code WEB-CORE-BODY-7}).
 *
 * <p>The rate is evaluated when the application asks for more content, as Jetty's own rate handler does: a
 * stall inside one read is bounded by the connector idle timeout, a trickle across reads by this check. The
 * bound on how long a body can be held is therefore about its size divided by the minimum rate plus the grace.
 *
 * <p>A violation is not thrown from {@code demand}: it is delivered as a failure chunk by the next
 * {@code read()}, where the application sees it like any other read failure, and the demand callback is run so
 * a reader waiting on the demand wakes up to read it. Once delivered, every later {@code read()} of that request
 * returns the same failure. State is kept per request, so the handler itself is stateless and safe to share
 * between concurrent requests.
 *
 * <p>Package-private: an implementation detail of {@link KekropWeb}.
 */
final class MinimumRequestDataRateHandler extends Handler.Wrapper {

    /**
     * How long the body read must have lasted before its average rate is judged: an average over a few
     * milliseconds says nothing about the client.
     */
    static final long GRACE_MILLIS = 1_000;

    private final long minimumBytesPerSecond;

    /**
     * Wraps {@code handler} so that every request passed to it is rate-checked.
     *
     * @param handler               the handler whose requests are rate-checked, never {@code null}
     * @param minimumBytesPerSecond the minimum average body rate, strictly positive
     * @throws IllegalArgumentException if {@code minimumBytesPerSecond} is not strictly positive
     *                                  ({@code 0} means "disabled": the caller installs no handler at all)
     */
    MinimumRequestDataRateHandler(@NotNull Handler handler, long minimumBytesPerSecond) {
        super(handler);
        if (minimumBytesPerSecond <= 0) {
            throw new IllegalArgumentException(
                    "minimumBytesPerSecond must be strictly positive (0 installs no handler), got "
                            + minimumBytesPerSecond
                            + ".");
        }
        this.minimumBytesPerSecond = minimumBytesPerSecond;
    }

    @Override
    public boolean handle(
            @NotNull Request request, @NotNull Response response, @NotNull Callback callback)
            throws Exception {
        RateCheckedRequest checked = new RateCheckedRequest(request);
        return super.handle(checked, new Response.Wrapper(checked, response), callback);
    }

    private final class RateCheckedRequest extends Request.Wrapper {
        /** Nanos of the first demand for body content, or {@code 0} before it (a request with no body never demands). */
        private volatile long firstDemandNanos;

        private volatile boolean started;
        private volatile Content.Chunk failure;

        /** Body bytes handed to the application so far; counted here because the wrapped request exposes no total. */
        private final AtomicLong bytesRead = new AtomicLong();

        private RateCheckedRequest(@NotNull Request request) {
            super(request);
        }

        @Override
        public void demand(@NotNull Runnable demandCallback) {
            if (!started) {
                started = true;
                firstDemandNanos = NanoTime.now();
            } else if (failure == null) {
                long elapsedNanos = NanoTime.since(firstDemandNanos);
                if (elapsedNanos >= TimeUnit.MILLISECONDS.toNanos(GRACE_MILLIS)) {
                    long rate = bytesRead.get() * TimeUnit.SECONDS.toNanos(1) / elapsedNanos;
                    if (rate < minimumBytesPerSecond) {
                        // Delivered through read(), where the application sees it, exactly as
                        // Jetty's own
                        // rate handler does; the demand callback is run so the reader wakes up and
                        // reads it.
                        failure =
                                Content.Chunk.from(
                                        new KekropBodyRateTooLowException(
                                                "read rate is too low: "
                                                        + rate
                                                        + " bytes per second, minimum "
                                                        + minimumBytesPerSecond));
                        demandCallback.run();
                        return;
                    }
                }
            }
            super.demand(demandCallback);
        }

        @Override
        public Content.Chunk read() {
            if (failure != null) {
                return failure;
            }
            Content.Chunk chunk = super.read();
            if (chunk != null) {
                bytesRead.addAndGet(chunk.remaining());
            }
            return chunk;
        }
    }
}
