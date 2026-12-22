package org.kekrop.web.core.server;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.eclipse.jetty.http.HttpFields;
import org.eclipse.jetty.io.Connection;
import org.eclipse.jetty.io.ManagedSelector;
import org.eclipse.jetty.io.SocketChannelEndPoint;
import org.eclipse.jetty.server.HttpConfiguration;
import org.eclipse.jetty.server.HttpConnectionFactory;
import org.eclipse.jetty.server.HttpStream;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.util.thread.Scheduler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Enforces WEB-CORE-SERVER-12 on Jetty's HTTP/1.1 connector.
 *
 * <p>Jetty has no head-timeout setting, so the deadline is assembled from three public extension points: a
 * {@link ServerConnector} subclass whose {@code newEndPoint} returns an endpoint that sees every read, an {@link
 * HttpConfiguration.Customizer} (the "head parsed" signal) and {@link Request#addHttpStreamWrapper} (the "request
 * finished" signal). The timer runs on Jetty's shared {@link Scheduler}, so no thread is held per connection.
 *
 * <p>Per endpoint a small state machine runs: {@code IDLE} (waiting for a request), {@code HEAD} (deadline armed),
 * {@code PROCESSING} (head parsed, deadline cancelled), back to {@code IDLE} when the request finishes. The
 * endpoint arms the deadline on the first {@code fill} it sees in {@code IDLE}: Jetty calls {@code fill} in that
 * state either because bytes arrived or because the parser holds an incomplete pipelined head from an earlier
 * read and needs more, and both mean a head is in progress. A protocol upgrade (WebSocket) retires the endpoint
 * from the machine for good.
 */
final class RequestHeadDeadline implements HttpConfiguration.Customizer {

    private enum State {
        IDLE,
        HEAD,
        PROCESSING,
        EXPIRED,
        UPGRADED,
        CLOSED
    }

    @Override
    public @NotNull Request customize(
            @NotNull Request request, @NotNull HttpFields.Mutable responseHeaders) {
        if (request.getConnectionMetaData().getConnection().getEndPoint()
                instanceof DeadlineEndPoint endPoint) {
            endPoint.headParsed();
            request.addHttpStreamWrapper(stream ->
                    new HttpStream.Wrapper(stream) {
                        @Override
                        public void succeeded() {
                            // Before the delegate: the connection re-arms its read inside the
                            // delegate's completion,
                            // and the next request's first byte must already find the endpoint in
                            // IDLE.
                            endPoint.requestFinished();
                            super.succeeded();
                        }

                        @Override
                        public void failed(@Nullable Throwable x) {
                            endPoint.requestFinished();
                            super.failed(x);
                        }
                    });
        }
        return request;
    }

    /**
     * Builds the plain-HTTP connector whose endpoints enforce {@code deadline}; the caller still adds a
     * {@link RequestHeadDeadline} to the same {@link HttpConfiguration} as a customizer.
     */
    static @NotNull ServerConnector newConnector(
            @NotNull Server server,
            @NotNull HttpConfiguration configuration,
            @NotNull Duration deadline) {
        return new ServerConnector(server, new HttpConnectionFactory(configuration)) {
            @Override
            protected @NotNull SocketChannelEndPoint newEndPoint(
                    @NotNull SocketChannel channel,
                    @NotNull ManagedSelector selector,
                    @NotNull SelectionKey key) {
                DeadlineEndPoint endPoint =
                        new DeadlineEndPoint(channel, selector, key, getScheduler(), deadline);
                endPoint.setIdleTimeout(getIdleTimeout());
                return endPoint;
            }
        };
    }

    private static final class DeadlineEndPoint extends SocketChannelEndPoint {

        private final @NotNull Scheduler scheduler;
        private final @NotNull Duration deadline;
        private final @NotNull AtomicReference<State> state = new AtomicReference<>(State.IDLE);
        private final @NotNull AtomicReference<Scheduler.@Nullable Task> timer =
                new AtomicReference<>();

        DeadlineEndPoint(
                @NotNull SocketChannel channel,
                @NotNull ManagedSelector selector,
                @NotNull SelectionKey key,
                @NotNull Scheduler scheduler,
                @NotNull Duration deadline) {
            super(channel, selector, key, scheduler);
            this.scheduler = scheduler;
            this.deadline = deadline;
        }

        @Override
        public int fill(@NotNull ByteBuffer buffer) throws IOException {
            int filled = super.fill(buffer);
            // A fill in IDLE means a new head is in progress, even when it returns no bytes: then
            // the parser
            // is asking for the rest of a pipelined head it already holds from an earlier read.
            if (filled >= 0 && state.compareAndSet(State.IDLE, State.HEAD)) {
                timer.set(
                        scheduler.schedule(this::expire, deadline.toNanos(), TimeUnit.NANOSECONDS));
                // A head parsed or a close racing the arming must not leave a live timer behind.
                if (state.get() != State.HEAD) {
                    cancelTimer();
                }
            }
            return filled;
        }

        void headParsed() {
            if (state.compareAndSet(State.HEAD, State.PROCESSING)) {
                cancelTimer();
            }
        }

        void requestFinished() {
            state.compareAndSet(State.PROCESSING, State.IDLE);
        }

        @Override
        public void upgrade(@NotNull Connection newConnection) {
            // A WebSocket (or any upgraded protocol) is not an HTTP head; its frames must never arm
            // the deadline.
            state.set(State.UPGRADED);
            cancelTimer();
            super.upgrade(newConnection);
        }

        @Override
        public void onClose(@Nullable Throwable cause) {
            state.set(State.CLOSED);
            cancelTimer();
            super.onClose(cause);
        }

        private void expire() {
            if (state.compareAndSet(State.HEAD, State.EXPIRED)) {
                close();
            }
        }

        private void cancelTimer() {
            Scheduler.Task task = timer.getAndSet(null);
            if (task != null) {
                task.cancel();
            }
        }
    }
}
