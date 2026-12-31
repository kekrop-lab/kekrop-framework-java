package org.kekrop.web.core.server;

import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;
import org.eclipse.jetty.util.Callback;
import org.eclipse.jetty.websocket.api.Session;
import org.eclipse.jetty.websocket.server.ServerUpgradeRequest;
import org.eclipse.jetty.websocket.server.ServerUpgradeResponse;
import org.eclipse.jetty.websocket.server.WebSocketCreator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.logger.KekropLogger;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.cors.SocketOriginPolicy;
import org.kekrop.web.core.json.KekropJson;
import org.kekrop.web.core.problem.ProblemDetails;
import org.kekrop.web.core.proxy.TrustedProxyResolver;
import org.kekrop.web.core.route.HttpVerb;
import org.kekrop.web.core.route.SocketAddressTable;
import org.kekrop.web.core.route.SocketMatch;

/**
 * The Jetty {@link WebSocketCreator} this module wires into the {@link
 * org.eclipse.jetty.websocket.server.WebSocketUpgradeHandler} alongside {@link RequestDispatchHandler}
 * ({@code WEB-CORE-SOCKET-2}): every genuine WebSocket handshake lands here,
 * is matched against the {@link SocketAddressTable}, and either becomes a connection dispatching to the
 * matched {@link KekropSocketHandler}, or is rejected with a {@code 404} {@link ProblemDetails} body
 * when nothing matches.
 *
 * <p><b>Package-private, deliberately — with {@link RequestDispatchHandler}, one of the two classes
 * where a Jetty type appears in a method signature</b> (see {@code WEB-CORE-STRUCTURE-5} for the
 * precise, checked boundary): the HTTP half and the socket half each confine their Jetty-typed
 * signatures to one package-private class. Its nested {@link Session.Listener}, one instance per
 * accepted connection, is the only other place a Jetty type ({@link Session}) appears in a method
 * signature in this module.
 *
 * <p><b>{@code createWebSocket} only ever runs for a genuine WebSocket handshake, never an ordinary HTTP
 * request</b> — verified against Jetty's own sources, not assumed: {@code
 * WebSocketUpgradeHandler.handle(...)} tries {@code ServerWebSocketContainer.handle(...)} first and
 * falls through to whatever {@link RequestDispatchHandler} is wired as its nested handler whenever that
 * returns {@code false}; {@code WebSocketMappings.upgrade(...)} in turn checks {@code
 * isWebSocketUpgradeRequest(request)} BEFORE ever consulting a registered mapping's creator. A single
 * catch-all mapping (see {@link KekropWeb}) is therefore safe: an ordinary HTTP request to any path,
 * including one this table also matches, never reaches this class at all.
 *
 * <p><b>Returning {@code null} from {@link #createWebSocket} is this class's own responsibility to
 * answer</b> ({@link WebSocketCreator}'s own contract: "If the implementation does not want to create a
 * WebSocket endpoint instance, it is responsible to send a response ... and then it may return {@code
 * null}") — {@link #writeNotFound} does exactly that, the identical {@link ProblemDetails} shape {@link
 * RequestDispatchHandler} uses for its own {@code 404}.
 *
 * <p><b>The {@code Origin} header is checked before anything else runs</b> ({@code WEB-CORE-CORS-10}); a
 * disallowed origin is refused with {@link #writeForbidden}, a {@code 403} answered before the protocol
 * switch, never a connection that opens and is then closed ({@link SocketOriginPolicy} holds the rule).
 *
 * <p><b>The connect-time interceptor entry point runs after the {@code Origin} check and after the route
 * match, never before either.</b> An address the {@link SocketAddressTable} does not
 * recognize at all must stay a plain {@code 404} and never reach a handler's own {@link
 * KekropSocketHandler#onConnect} — {@link #connect} is only ever invoked for a {@link
 * SocketMatch.Matched}. A {@link SocketConnectOutcome.Refused} outcome is answered the same way as the
 * {@code Origin}/{@code 404} refusals above — an HTTP status written directly on the handshake response,
 * never a connection that opens and is then closed — and an {@code Exception} or {@code LinkageError}
 * escaping {@code onConnect} itself is logged and answered with a generic {@code 500} (see {@link
 * #connect}'s own Javadoc). Either way, no
 * {@link SocketConnectionListener} is ever constructed for a refused/failed connect, so no connection is
 * ever created or registered.
 *
 * <p><b>The client address/scheme are resolved once, at the very top of {@link #createWebSocket}, before
 * the {@code Origin} check.</b> The resulting {@link
 * org.kekrop.web.core.proxy.TrustedProxyResolver.Resolution} feeds {@link SocketOriginPolicy#isAllowed}'s
 * own {@code effectiveScheme} argument AND, unchanged, the connect-time {@link KekropWebRequest} built
 * later in {@link #connect} — never re-derived twice for the same handshake. See {@code WEB-CORE-PROXY-3} for the
 * resolution rule and {@code WEB-CORE-CORS-15} for what a resolved scheme changes
 * about the {@code Origin} check.
 */
final class SocketDispatchHandler implements WebSocketCreator {

    /**
     * WebSocket message counters, through the {@code kekrop-metrics}
     * API only — incremented in {@link SocketConnectionListener#onWebSocketText} (this field) and
     * {@link SocketConnectionListener#sendText} ({@link #METRIC_WS_MESSAGES_OUT}). Untagged, JVM-wide
     * counts — the scope names no
     * per-address/per-connection breakdown, and {@code KekropMetrics.counter}'s own "same name/tags
     * identity returns the same counter" contract (unlike a gauge's supplier) makes a plain, repeated,
     * uncached lookup here exactly as correct as a cached one, matching {@code ConnectionPool}'s own
     * inline {@code KekropMetrics.counter}/{@code .timer} calls in {@code kekrop-database-core}.
     */
    private static final @NotNull String METRIC_WS_MESSAGES_IN = "ws.messages.in";

    /** @see #METRIC_WS_MESSAGES_IN */
    private static final @NotNull String METRIC_WS_MESSAGES_OUT = "ws.messages.out";

    /** The inbound header this class reads to decide whether a handshake is cross-origin at all. */
    private static final @NotNull String ORIGIN_HEADER = "Origin";

    /**
     * The inbound header {@link SocketOriginPolicy} compares a cross-origin {@value #ORIGIN_HEADER}
     * against, to recognize a same-origin handshake with no configuration required.
     */
    private static final @NotNull String HOST_HEADER = "Host";

    /** RFC 7239's own header, preferred over {@value #X_FORWARDED_FOR_HEADER} when present. */
    private static final @NotNull String FORWARDED_HEADER = "Forwarded";

    /** Consulted only when {@value #FORWARDED_HEADER} is absent. */
    private static final @NotNull String X_FORWARDED_FOR_HEADER = "X-Forwarded-For";

    /** Consulted only when {@value #FORWARDED_HEADER} is absent; its own {@code proto=} wins. */
    private static final @NotNull String X_FORWARDED_PROTO_HEADER = "X-Forwarded-Proto";

    /** How long a connection closed by the server may take to end before it is cut off. */
    private static final @NotNull Duration CLOSE_CUT_OFF = Duration.ofSeconds(10);

    private static final @NotNull String KEEP_ALIVE_REASON = "keep-alive timed out";

    private static final @NotNull KekropLogger LOG =
            KekropLogger.getLogger(SocketDispatchHandler.class);

    private final @NotNull SocketAddressTable<KekropSocketHandler> sockets;

    private final @NotNull SocketConnectionRegistry registry;
    private final @NotNull SocketOriginPolicy originPolicy;
    private final @NotNull KekropWebConfig config;
    private final @NotNull TrustedProxyResolver trustedProxyResolver;

    SocketDispatchHandler(
            @NotNull SocketAddressTable<KekropSocketHandler> sockets,
            @NotNull SocketConnectionRegistry registry,
            @NotNull SocketOriginPolicy originPolicy,
            @NotNull KekropWebConfig config,
            @NotNull TrustedProxyResolver trustedProxyResolver) {
        this.sockets = sockets;
        this.registry = registry;
        this.originPolicy = originPolicy;
        this.config = config;
        this.trustedProxyResolver = trustedProxyResolver;
    }

    /**
     * Decides one WebSocket handshake: refuses a disallowed {@code Origin} ({@code 403}) or an unmatched
     * address ({@code 404}), otherwise runs the connect-time {@code onConnect} entry point.
     *
     * @return the listener of the accepted connection, or {@code null} after the refusal has been written
     *         on the handshake response
     */
    @Override
    public @Nullable Object createWebSocket(
            @NotNull ServerUpgradeRequest request,
            @NotNull ServerUpgradeResponse response,
            @NotNull Callback callback) {
        String origin = request.getHeaders().get(ORIGIN_HEADER);
        // Resolved once, here, and reused both for the Origin check below and for the connect-time
        // KekropWebRequest built later - never re-derived, so every reader of this
        // handshake's client address/scheme agrees.
        TrustedProxyResolver.Resolution resolution =
                trustedProxyResolver.resolve(
                        Request.getRemoteAddr(request),
                        combinedHeaderValue(request, FORWARDED_HEADER),
                        combinedHeaderValue(request, X_FORWARDED_FOR_HEADER),
                        combinedHeaderValue(request, X_FORWARDED_PROTO_HEADER));
        if (!originPolicy.isAllowed(
                origin, request.getHeaders().get(HOST_HEADER), resolution.scheme())) {
            writeForbidden(response, callback, origin);
            return null;
        }
        String path = request.getHttpURI().getDecodedPath();
        SocketMatch<KekropSocketHandler> match = sockets.match(path);
        // SocketMatch is sealed over exactly these two cases (its own Javadoc) - no default branch,
        // so
        // a future third case fails this build rather than falling through silently. A NotFound
        // address
        // must stay a plain 404 and never reach a handler's own onConnect - connect(...) is
        // only ever invoked for a genuine Matched.
        return switch (match) {
            case SocketMatch.Matched<KekropSocketHandler> matched ->
                    connect(matched, request, response, callback, resolution);
            case SocketMatch.NotFound<KekropSocketHandler> ignored -> {
                writeNotFound(response, callback, path);
                yield null;
            }
        };
    }

    /**
     * Runs the connect-time interceptor entry point for a
     * genuinely matched address. A {@link SocketConnectOutcome.Refused} outcome is answered exactly like
     * the {@code Origin}/{@code 404} refusals in {@link #createWebSocket} - an HTTP status written
     * directly on the handshake response, never a connection that opens and is then closed. A failure
     * escaping {@link KekropSocketHandler#onConnect} or {@link KekropSocketHandler#keepAlive} is
     * logged and answered with a generic {@code 500}: unlike a failure escaping {@link KekropSocketHandler#onOpen}/{@link
     * KekropSocketHandler#onMessage}/{@link KekropSocketHandler#onClose} (see that interface's own
     * Javadoc for why those have no status code to map to), the handshake's own HTTP response is still
     * open at this point, and {@link WebSocketCreator}'s own contract requires this method to answer it
     * before returning {@code null} - so this failure both CAN be reported the ordinary way and MUST be.
     * Either way, no {@link SocketConnectionListener} is ever constructed here, so no connection is ever
     * created or registered for a refused/failed connect.
     *
     * <p><b>{@code catch (Exception | LinkageError failure)}, the identical widening WEB-CORE-DISPATCH-5
     * already applies to {@link RequestDispatchHandler}'s own dispatch, not merely {@code
     * catch (Exception)}.</b> {@code onConnect} is exactly where a generated interceptor
     * dispatcher runs, and mismatched generated bytecode makes a {@code LinkageError} a real risk
     * here — a {@code LinkageError} is an {@link
     * Error}, never caught by a bare {@code catch (Exception)}, and would otherwise escape straight into
     * Jetty's own protocol switch, which must not happen. {@code OutOfMemoryError}/{@code
     * StackOverflowError} stay uncaught either way: both are {@code VirtualMachineError}, a disjoint
     * {@code Error} branch WEB-CORE-DISPATCH-5 already excludes for the identical reason - this class must never widen
     * to a bare {@code catch (Throwable)}, which would report an out-of-memory JVM as an ordinary
     * {@code 500} and let the server carry on as if it had handled something recoverable.
     */
    private @Nullable Object connect(
            @NotNull SocketMatch.Matched<KekropSocketHandler> matched,
            @NotNull ServerUpgradeRequest request,
            @NotNull ServerUpgradeResponse response,
            @NotNull Callback callback,
            @NotNull TrustedProxyResolver.Resolution resolution) {
        KekropWebRequest connectRequest =
                buildConnectRequest(request, matched.pathVariables(), config, resolution);
        SocketConnectOutcome outcome;
        KekropSocketKeepAlive keepAlive = null;
        String running = "onConnect";
        try {
            outcome = matched.handler().onConnect(connectRequest);
            if (outcome instanceof SocketConnectOutcome.Accepted) {
                running = "keepAlive";
                keepAlive = matched.handler().keepAlive();
            }
        } catch (Exception | LinkageError failure) {
            LOG.warn(
                    "Unhandled "
                            + failure.getClass().getSimpleName()
                            + " in socket "
                            + running
                            + " for address '"
                            + matched.address()
                            + "':\n"
                            + stackTraceOf(failure));
            writeProblem(response, callback, ProblemDetails.internalServerError());
            return null;
        }
        // SocketConnectOutcome is sealed over exactly these two cases (its own Javadoc) - no
        // default
        // branch, so a future third case fails this build rather than falling through silently.
        return switch (outcome) {
            case SocketConnectOutcome.Accepted accepted ->
                    new SocketConnectionListener(
                            matched.handler(),
                            matched.address(),
                            connectRequest,
                            registry,
                            accepted.interceptorValues(),
                            keepAlive);
            case SocketConnectOutcome.Refused refused -> {
                writeProblem(response, callback, refused.problem());
                yield null;
            }
        };
    }

    private void writeNotFound(
            @NotNull Response response, @NotNull Callback callback, @NotNull String path) {
        ProblemDetails problem =
                ProblemDetails.notFound("No socket address matches '" + path + "'.");
        writeProblem(response, callback, problem);
    }

    private void writeForbidden(
            @NotNull Response response, @NotNull Callback callback, @Nullable String origin) {
        ProblemDetails problem =
                ProblemDetails.of(
                        403,
                        "Forbidden",
                        "Origin '"
                                + origin
                                + "' is not allowed to open a socket connection to this server.",
                        "FORBIDDEN");
        writeProblem(response, callback, problem);
    }

    private static void writeProblem(
            @NotNull Response response,
            @NotNull Callback callback,
            @NotNull ProblemDetails problem) {
        response.setStatus(problem.status());
        response.getHeaders().put("Content-Type", "application/problem+json; charset=UTF-8");
        byte[] body = KekropJson.writeValueAsBytes(problem);
        response.write(true, ByteBuffer.wrap(body), callback);
    }

    /**
     * Combines EVERY instance of the request header {@code headerName} into one value, never just the
     * first — see the identical helper's own Javadoc in {@link RequestDispatchHandler} for why a
     * first-instance-only read fails open. It is not shared between the two classes: a plain header
     * combine, unlike {@link RequestExtraction}'s own extraction, is too small to be worth a shared
     * package-private type.
     *
     * @return the combined, comma-joined value, or {@code null} when the header carries no instance at all
     */
    private static @Nullable String combinedHeaderValue(
            @NotNull Request request, @NotNull String headerName) {
        List<String> values = request.getHeaders().getCSV(headerName, false);
        return values.isEmpty() ? null : String.join(", ", values);
    }

    private static @NotNull KekropWebRequest buildConnectRequest(
            @NotNull ServerUpgradeRequest request,
            @NotNull Map<String, String> pathVariables,
            @NotNull KekropWebConfig config,
            @NotNull TrustedProxyResolver.Resolution resolution) {
        // A WebSocket handshake's body is never meaningful (RFC 6455's own upgrade request carries
        // none this framework ever reads), so - unlike RequestDispatchHandler.buildRequest - this
        // deliberately never touches the live Jetty request's body stream, which could otherwise
        // interfere with the low-level protocol switch this method runs during. config still
        // travels
        // with it: this handshake request is built by the SAME server SocketDispatchHandler
        // itself was constructed for, so it carries that server's own config, even though a socket
        // connect request never binds a multipart body and so never actually reads it.
        // address/scheme
        // are the SAME resolution already computed once in createWebSocket, for the Origin
        // check above - never re-derived here.
        return new KekropWebRequest(
                HttpVerb.GET,
                request.getHttpURI().getDecodedPath(),
                RequestExtraction.target(request),
                Map.copyOf(pathVariables),
                RequestExtraction.queryParams(request),
                RequestExtraction.lowerCaseHeaders(request),
                RequestExtraction.cookies(request),
                InputStream.nullInputStream(),
                resolution.address(),
                config,
                resolution.scheme());
    }

    private static @NotNull String stackTraceOf(@NotNull Throwable failure) {
        StringWriter buffer = new StringWriter();
        failure.printStackTrace(new PrintWriter(buffer));
        return buffer.toString();
    }

    /**
     * One accepted connection's whole lifecycle: builds the {@link KekropSocketConnection}
     * facade once the handshake actually completes, registers/deregisters it in the {@link
     * SocketConnectionRegistry}, and dispatches every Jetty callback to the matched {@link
     * KekropSocketHandler}, catching and logging (never propagating) whatever a handler method lets
     * escape — the socket-half mirror of {@link RequestDispatchHandler}'s own escaped-exception
     * handling, except there is no generic error response to fall back to (see {@link
     * KekropSocketHandler}'s own Javadoc for why).
     *
     * <p><b>{@code interceptorValues} is whatever {@link KekropSocketHandler#onConnect}
     * already decided to accept the connection with</b> — resolved once in {@link
     * SocketDispatchHandler#connect}, before this listener is ever constructed, and attached under
     * {@link KekropSocketConnection#FRAMEWORK_INTERCEPTOR_KEY} inside {@link #onWebSocketOpen}, before
     * {@link KekropSocketHandler#onOpen} runs.
     *
     * <p><b>{@link Session.Listener.AutoDemanding}, not the plain {@link Session.Listener}</b> — this
     * class never calls {@link Session#demand()} itself; the container demands the next frame
     * automatically once each callback returns, so {@link #onWebSocketText} can never fire before {@link
     * #onWebSocketOpen} has already built and registered {@link #connection}.
     *
     * <p><b>Cleanup runs exactly once, whichever way the connection ends.</b> Jetty may terminate a connection via {@link #onWebSocketClose} (a
     * clean close, client- or server-initiated) OR {@link #onWebSocketError} (a dropped connection, a
     * protocol violation) — not necessarily exclusively one or the other. {@link #closed} is a one-shot
     * latch: whichever callback fires first performs the registry removal and the {@code @OnClose}
     * dispatch exactly once; a second terminal callback (either shape) is a safe no-op, so a connection
     * that dies without a clean close is still removed.
     *
     * <p><b>A server close</b> ({@link KekropSocketConnection#close(int, String)}) removes the
     * connection from the registry at the call and arms a cut-off, which the end of the connection
     * cancels. Jetty's own {@link Session#disconnect()} drops the socket without waiting for the
     * queued frames, so it also ends a connection whose client does not read.
     *
     * <p><b>A keep-alive</b> ({@link SocketHeartbeat}) takes the place of the idle timeout while the
     * connection is open: the timeout is switched off at the open, since the interval may be longer
     * than it, and restored at the end, where it again bounds a closing handshake that the client
     * does not finish. A close frame the transport sends on its own (a protocol violation) is
     * bounded by the keep-alive: its next ping cannot be answered, and its server close arms the
     * cut-off.
     *
     * <p><b>{@code public}, deliberately — even though {@link SocketDispatchHandler} itself is
     * package-private.</b> Jetty's own core dispatch invokes every {@link Session.Listener} callback
     * through a reflective method handle it resolves via {@link java.lang.invoke.MethodHandles
     * #publicLookup()} regardless of whether the endpoint implements the listener interface or uses the
     * annotation style — verified empirically: a {@code private} nested class here fails
     * every handshake with {@code RuntimeException: Unable to access method ... onWebSocketOpen(...)},
     * even though the method itself is already {@code public} (an interface override always is). A
     * public nested class inside a package-private top-level class is ordinary, legal Java — its own
     * {@code ACC_PUBLIC} class-file flag is independent of the enclosing class's — so this widens
     * nothing about {@link SocketDispatchHandler}'s own package-private surface.
     */
    public static final class SocketConnectionListener implements Session.Listener.AutoDemanding {

        private final @NotNull KekropSocketHandler handler;
        private final @NotNull String address;
        private final @NotNull KekropWebRequest connectRequest;
        private final @NotNull SocketConnectionRegistry registry;
        private final @NotNull Map<@NotNull Object, @NotNull Object> interceptorValues;
        private final @NotNull AtomicBoolean closed = new AtomicBoolean(false);
        private volatile @Nullable KekropSocketConnection connection;
        private final @NotNull AtomicReference<@Nullable Future<?>> cutOff =
                new AtomicReference<>();
        private final @Nullable KekropSocketKeepAlive keepAlive;
        private volatile @Nullable SocketHeartbeat heartbeat;

        /** Restores the idle timeout the keep-alive switched off. */
        private volatile @Nullable Runnable restoreIdleTimeout;

        SocketConnectionListener(
                @NotNull KekropSocketHandler handler,
                @NotNull String address,
                @NotNull KekropWebRequest connectRequest,
                @NotNull SocketConnectionRegistry registry,
                @NotNull Map<@NotNull Object, @NotNull Object> interceptorValues,
                @Nullable KekropSocketKeepAlive keepAlive) {
            this.keepAlive = keepAlive;
            this.handler = handler;
            this.address = address;
            this.connectRequest = connectRequest;
            this.registry = registry;
            this.interceptorValues = interceptorValues;
        }

        @Override
        public void onWebSocketOpen(@NotNull Session session) {
            KekropSocketConnection opened =
                    new KekropSocketConnection(
                            address,
                            body -> sendText(session, body),
                            () -> startServerClose(session),
                            (statusCode, reason) -> sendClose(session, statusCode, reason));
            // The interceptor-produced values (possibly the empty map the default onConnect
            // returns) are attached under the reserved key BEFORE handler.onOpen runs below, so
            // every
            // callback on this connection - onOpen included - can read them back via
            // KekropSocketConnection#attachment(FRAMEWORK_INTERCEPTOR_KEY).
            opened.attach(KekropSocketConnection.FRAMEWORK_INTERCEPTOR_KEY, interceptorValues);
            connection = opened;
            // Before the registry publishes the connection: a close() from another thread has to
            // find the heartbeat it must stop.
            if (keepAlive != null) {
                startHeartbeat(session, opened, keepAlive);
            }
            registry.add(address, opened);
            callbackStarted();
            try {
                handler.onOpen(opened, connectRequest);
            } catch (Exception failure) {
                LOG.warn(
                        "Unhandled exception in socket onOpen for address '"
                                + address
                                + "':\n"
                                + stackTraceOf(failure));
            } finally {
                callbackEnded();
            }
        }

        @Override
        public void onWebSocketPong(@NotNull ByteBuffer payload) {
            SocketHeartbeat running = heartbeat;
            if (running != null) {
                running.pongReceived();
            }
        }

        @Override
        public void onWebSocketText(@NotNull String message) {
            KekropSocketConnection open =
                    Objects.requireNonNull(
                            connection,
                            "a text frame arrived before onWebSocketOpen ran -- violates AutoDemanding's own contract");
            KekropMetrics.counter(METRIC_WS_MESSAGES_IN).increment();
            if (open.closeRequested()) {
                return;
            }
            callbackStarted();
            try {
                handler.onMessage(open, message);
            } catch (Exception failure) {
                LOG.warn(
                        "Unhandled exception in socket onMessage for address '"
                                + address
                                + "':\n"
                                + stackTraceOf(failure));
            } finally {
                callbackEnded();
            }
        }

        @Override
        public void onWebSocketClose(int statusCode, @Nullable String reason) {
            closeOnce();
        }

        @Override
        public void onWebSocketError(@NotNull Throwable cause) {
            LOG.warn(
                    "WebSocket transport error on address '"
                            + address
                            + "':\n"
                            + stackTraceOf(cause));
            closeOnce();
        }

        private void closeOnce() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            cancelCutOff();
            endHeartbeat();
            KekropSocketConnection open = connection;
            if (open == null) {
                // The handshake never actually completed (onWebSocketOpen never ran) - nothing was
                // ever
                // registered, and there is no connection to hand a generated handler's onClose.
                return;
            }
            registry.remove(address, open);
            try {
                handler.onClose(open);
            } catch (Exception failure) {
                LOG.warn(
                        "Unhandled exception in socket onClose for address '"
                                + address
                                + "':\n"
                                + stackTraceOf(failure));
            }
        }

        private void startServerClose(@NotNull Session session) {
            registry.remove(
                    address,
                    Objects.requireNonNull(connection, "close before the connection opened"));
            stopHeartbeat();
            if (closed.get()) {
                return;
            }
            cutOff.set(SocketTimer.schedule(CLOSE_CUT_OFF, session::disconnect));
            // The connection may have ended while the cut-off was being armed.
            if (closed.get()) {
                cancelCutOff();
            }
        }

        private void sendClose(@NotNull Session session, int statusCode, @NotNull String reason) {
            if (closed.get()) {
                return;
            }
            // A failure means the connection is ending already; the cut-off covers every other
            // case.
            session.close(statusCode, reason, org.eclipse.jetty.websocket.api.Callback.NOOP);
        }

        private void startHeartbeat(
                @NotNull Session session,
                @NotNull KekropSocketConnection opened,
                @NotNull KekropSocketKeepAlive settings) {
            Duration idleTimeout = session.getIdleTimeout();
            session.setIdleTimeout(Duration.ZERO);
            restoreIdleTimeout = () -> session.setIdleTimeout(idleTimeout);
            SocketHeartbeat started =
                    new SocketHeartbeat(
                            settings,
                            // A ping that cannot be sent stays unanswered, which ends the
                            // connection.
                            () ->
                                    session.sendPing(
                                            ByteBuffer.allocate(0),
                                            org.eclipse.jetty.websocket.api.Callback.NOOP),
                            () -> opened.close(settings.closeCode(), KEEP_ALIVE_REASON));
            heartbeat = started;
            started.start();
            // The connection may have ended while the keep-alive was being started.
            if (closed.get()) {
                endHeartbeat();
            }
        }

        private void callbackStarted() {
            SocketHeartbeat running = heartbeat;
            if (running != null) {
                running.callbackStarted();
            }
        }

        private void callbackEnded() {
            SocketHeartbeat running = heartbeat;
            if (running != null) {
                running.callbackEnded();
            }
        }

        private void stopHeartbeat() {
            SocketHeartbeat running = heartbeat;
            if (running != null) {
                running.stop();
            }
        }

        /** Stops the keep-alive of an ended connection and gives it its idle timeout back. */
        private void endHeartbeat() {
            stopHeartbeat();
            Runnable restore = restoreIdleTimeout;
            if (restore != null) {
                restore.run();
            }
        }

        private void cancelCutOff() {
            Future<?> armed = cutOff.getAndSet(null);
            if (armed != null) {
                armed.cancel(false);
            }
        }

        private void sendText(@NotNull Session session, @NotNull Object body) {
            String json = KekropJson.writeValueAsString(body);
            KekropMetrics.counter(METRIC_WS_MESSAGES_OUT).increment();
            session.sendText(
                    json,
                    org.eclipse.jetty.websocket.api.Callback.from(
                            () -> {},
                            failure ->
                                    LOG.warn(
                                            "Failed to send socket message to address '"
                                                    + address
                                                    + "':\n"
                                                    + stackTraceOf(failure))));
        }
    }
}
