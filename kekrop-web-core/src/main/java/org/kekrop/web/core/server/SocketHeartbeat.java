package org.kekrop.web.core.server;

import java.time.Duration;
import java.util.concurrent.Future;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The keep-alive of one connection: it pings, waits for the pong and reports a client that did not
 * answer in time. At most one delayed action is pending, on {@link SocketTimer}, and {@link #stop()}
 * cancels it. The ping and the report run outside the lock: both can end up in a user's callback.
 *
 * <p><b>Time inside a callback does not count against the client</b>, because the next frame, and so
 * the pong, is not read before the callback returns. A ping that waited through a callback also gets
 * {@link #READ_GRACE_NANOS} on top of its time, so that a check falling due just after the callback
 * does not beat the read of a pong that has already arrived. It is added once per ping and not at
 * every callback, or a client that keeps sending messages and never answers would stay open.
 */
final class SocketHeartbeat {

    private static final long READ_GRACE_NANOS = Duration.ofSeconds(1).toNanos();

    private final long intervalNanos;
    private final long timeoutNanos;
    private final @NotNull Runnable ping;
    private final @NotNull Runnable unanswered;

    // All fields below are guarded by this.
    private @Nullable Future<?> pending;
    private boolean stopped;
    private boolean awaitingPong;
    private long pingNumber;
    private long pingedAt;
    private boolean inCallback;
    private long callbackStartedAt;

    /** Time spent in callbacks since the last ping was sent. */
    private long callbackNanos;

    private boolean callbackSincePing;

    /**
     * @param keepAlive  the times to keep
     * @param ping       sends one ping frame without blocking
     * @param unanswered runs at most once, when a ping stayed unanswered for too long
     */
    SocketHeartbeat(
            @NotNull KekropSocketKeepAlive keepAlive,
            @NotNull Runnable ping,
            @NotNull Runnable unanswered) {
        this.intervalNanos = Duration.ofSeconds(keepAlive.intervalSeconds()).toNanos();
        this.timeoutNanos = Duration.ofSeconds(keepAlive.pongTimeoutSeconds()).toNanos();
        this.ping = ping;
        this.unanswered = unanswered;
    }

    /** Schedules the first ping, one interval from now. */
    synchronized void start() {
        if (!stopped) {
            schedulePing(intervalNanos);
        }
    }

    /** Ends the keep-alive for good. */
    synchronized void stop() {
        stopped = true;
        cancelPending();
    }

    synchronized void callbackStarted() {
        inCallback = true;
        callbackStartedAt = System.nanoTime();
        callbackSincePing = true;
    }

    synchronized void callbackEnded() {
        inCallback = false;
        if (stopped || !awaitingPong) {
            return;
        }
        long now = System.nanoTime();
        // Only the part of the callback that ran after the ping was sent.
        callbackNanos += now - (callbackStartedAt - pingedAt > 0 ? callbackStartedAt : pingedAt);
        // A check that fell due during the callback gave up its place; put it back.
        if (pending == null) {
            scheduleCheck(Math.max(0, remainingNanos(now)));
        }
    }

    synchronized void pongReceived() {
        if (stopped || !awaitingPong) {
            return;
        }
        awaitingPong = false;
        cancelPending();
        schedulePing(Math.max(0, intervalNanos - (System.nanoTime() - pingedAt)));
    }

    private void sendPing() {
        synchronized (this) {
            if (stopped) {
                return;
            }
            // The time runs from the submission: a client that does not read never gets the ping.
            awaitingPong = true;
            pingNumber++;
            pingedAt = System.nanoTime();
            callbackNanos = 0;
            callbackSincePing = inCallback;
            scheduleCheck(timeoutNanos);
        }
        ping.run();
    }

    private void check(long number) {
        synchronized (this) {
            // A check of an already answered ping may have started before it could be cancelled.
            if (stopped || !awaitingPong || number != pingNumber) {
                return;
            }
            pending = null;
            if (inCallback) {
                return;
            }
            long remaining = remainingNanos(System.nanoTime());
            if (remaining > 0) {
                scheduleCheck(remaining);
                return;
            }
            stopped = true;
        }
        unanswered.run();
    }

    private long remainingNanos(long now) {
        long limit = timeoutNanos + (callbackSincePing ? READ_GRACE_NANOS : 0);
        return limit - (now - pingedAt - callbackNanos);
    }

    private void schedulePing(long delayNanos) {
        pending = SocketTimer.schedule(Duration.ofNanos(delayNanos), this::sendPing);
    }

    private void scheduleCheck(long delayNanos) {
        long number = pingNumber;
        pending = SocketTimer.schedule(Duration.ofNanos(delayNanos), () -> check(number));
    }

    private void cancelPending() {
        if (pending != null) {
            pending.cancel(false);
            pending = null;
        }
    }
}
