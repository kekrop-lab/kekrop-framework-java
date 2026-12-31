package org.kekrop.web.core.server;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.BindException;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.eclipse.jetty.io.ConnectionStatistics;
import org.eclipse.jetty.server.HttpConfiguration;
import org.eclipse.jetty.server.NetworkConnectionLimit;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.util.thread.QueuedThreadPool;
import org.eclipse.jetty.websocket.server.WebSocketUpgradeHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.logger.KekropLogger;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.web.core.KekropWebCoreException;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.cors.CorsPolicy;
import org.kekrop.web.core.cors.SocketOriginPolicy;
import org.kekrop.web.core.document.ApiDocumentAssembler;
import org.kekrop.web.core.document.ApiDocumentMergeException;
import org.kekrop.web.core.problem.ProblemDetails;
import org.kekrop.web.core.proxy.TrustedProxyResolver;
import org.kekrop.web.core.route.HttpVerb;
import org.kekrop.web.core.route.RouteTable;
import org.kekrop.web.core.route.SocketAddressTable;

/**
 * The direct entry point for an application that does not use the {@code kekrop-lifecycle} module
 * loader ({@code WEB-CORE-SERVER-3}) — the module path ({@code
 * org.kekrop.web.core.KekropWebModule}) is the alternative for an application that does.
 *
 * <p><b>Same idiom as {@code KekropDatabase}</b>: a static factory returns the running
 * instance itself, which is {@link AutoCloseable} and carries its own {@link #stop()}.
 *
 * <p><b>"Prepare" and "open the port" are deliberately separable, not fused into one {@link #start}</b>
 * (the reason {@link org.kekrop.lifecycle.KekropModule#started()} exists at all: a
 * web-serving module's port must not open before the rest of the application, including another
 * module's own database connection, has come up). {@link #prepare} discovers every registered route and
 * builds the (not yet listening) Jetty server; {@link #open} binds the port and starts accepting
 * connections. {@link #start} is the direct path's convenience composing the two in sequence;
 * {@code KekropWebModule} calls {@link #prepare} from its own {@code init()} and {@link #open} from its
 * own {@code started()}, reusing exactly this split rather than reimplementing it.
 *
 * <p><b>Route discovery, {@code ServiceLoader}-based, no central list anywhere</b> (like
 * {@code KekropEntityRegistrar}): every {@link
 * KekropWebRouteRegistrar} on the classpath is discovered and asked to register its own routes into one
 * shared {@link RouteTable.Builder} before the table is built once. A classpath with none registered
 * yet (no {@code kekrop-web-handler}-generated controller shipped) yields an empty, always-{@code 404}
 * table — a legitimate state, not a misconfiguration, since generating dispatcher classes is the scope of
 * {@code kekrop-web-handler}.
 *
 * <p><b>The socket half shares the SAME server and the SAME port.</b> {@link #prepare} also
 * discovers every {@link KekropSocketRouteRegistrar} and wires a {@link
 * WebSocketUpgradeHandler} in front of the {@link RequestDispatchHandler} above — see {@link
 * SocketDispatchHandler}'s own Javadoc for why a single catch-all mapping there never intercepts an
 * ordinary HTTP request. {@link #address(String)} is the static service {@code @ToAddress} and an
 * unsolicited, out-of-band send both resolve to.
 *
 * <p><b>CORS:</b> the very same discovered registrars are also asked for their own
 * {@link KekropWebRouteRegistrar#declaredHeaderNames()}, aggregated into one
 * {@link org.kekrop.web.core.cors.CorsPolicy} alongside {@link KekropWebConfig}'s hand-configured
 * origins/credentials/max-age — built once here, at {@link #prepare} time, and handed to
 * {@link RequestDispatchHandler}, which is the only place a CORS decision is actually applied to a
 * request.
 *
 * <p><b>Configurable Jetty limits.</b> {@link #prepare} builds the {@code
 * Server}'s own thread pool from {@link KekropWebConfig#minThreads()}/{@link KekropWebConfig#maxThreads()},
 * sets the connector's idle timeout from {@link KekropWebConfig#idleTimeoutSeconds()}, sets the request
 * header size from {@link KekropWebConfig#maxHeaderSizeBytes()} (a header block over this limit is
 * Jetty's own {@code 431} response, produced before routing — no {@code ProblemDetails} body), and
 * installs a connection limit only when {@link KekropWebConfig#maxConnections()} is strictly positive
 * ({@code 0}, the default, means unlimited — Jetty's own out-of-the-box behaviour, so installing nothing
 * at all is the correct "no change" reading of that default). Every one of these five members defaults
 * to Jetty's own current out-of-the-box value, so a consumer supplying no {@code kekrop.properties} at
 * all sees no behaviour change. The non-multipart request-body size cap itself
 * is enforced by {@link RequestDispatchHandler}, not here — see that class's own Javadoc.
 *
 * <p><b>The socket handshake's own {@code Origin} check reuses that same
 * {@link org.kekrop.web.core.cors.CorsPolicy} instance</b>, wrapped in one
 * {@link SocketOriginPolicy} handed to {@link SocketDispatchHandler} — see that class's own Javadoc for
 * why a handshake needs a rule of its own rather than {@code CorsPolicy}'s ordinary one reused verbatim.
 *
 * <p><b>Trusted-proxy resolution of the client address and scheme.</b> One
 * {@link TrustedProxyResolver} is built here, from {@link KekropWebConfig#trustedProxies()}, and shared
 * by {@link RequestDispatchHandler} and {@link SocketDispatchHandler} alike — never rebuilt per request.
 * See {@code WEB-CORE-PROXY-3} for the resolution rule itself.
 *
 * <p><b>Optionally serving the generated OpenAPI and AsyncAPI documents over HTTP.</b> When {@link
 * org.kekrop.web.core.config.KekropWebConfig#apiDocumentServedOverHttp()} is {@code true}, {@link
 * #prepare} registers two more {@code GET} routes — {@link #OPENAPI_DOCUMENT_PATH} and {@link
 * #ASYNCAPI_DOCUMENT_PATH} — into the SAME {@link RouteTable.Builder} every discovered {@link
 * KekropWebRouteRegistrar} contributes to — so a consumer declaring either identical path gets the
 * ordinary {@link org.kekrop.web.core.route.DuplicateRouteException} build error from that shared
 * builder, never a silent shadow in either direction. One flag gates both documents; there is no second
 * flag. Off by default (the config flag's own default) so an extra open endpoint is never ambient in
 * production; when off, neither route is registered and both paths are an ordinary {@code 404} from the
 * route table, never a {@code 403} — see {@link org.kekrop.web.core.config.KekropWebConfig} WEB-CORE-CONFIG-8,
 * WEB-CORE-DOCUMENT-11. Each
 * document is assembled exactly ONCE, here, at {@code prepare} time, via {@link
 * ApiDocumentAssembler#assembleOpenApi(ClassLoader, String, String)}/{@link
 * ApiDocumentAssembler#assembleAsyncApi(ClassLoader, String, String)}
 * — the fragments each reads are written once, at build time, and never change while this process runs,
 * so a per-request re-merge would only reproduce the identical bytes on every request. A merge failure
 * at startup does not abort {@code prepare} or take the rest of the server down: it is logged in full
 * and the route still answers, every request, with a plain {@code 500} — see {@link
 * #openApiDocumentHandler(ClassLoader, String, String)}/{@link #asyncApiDocumentHandler(ClassLoader,
 * String, String)}'s own Javadoc for the full reasoning ({@code WEB-CORE-DOCUMENT-11}).
 *
 * <p><b>Jetty thread-pool and connection metrics, through the
 * {@code kekrop-metrics} API only.</b> {@link #prepare} registers four gauges over the {@code
 * QueuedThreadPool} it already builds ({@link #METRIC_JETTY_THREADS_SIZE}/{@link
 * #METRIC_JETTY_THREADS_BUSY}/{@link #METRIC_JETTY_THREADS_IDLE}/{@link #METRIC_JETTY_THREADS_QUEUE})
 * and one over a {@code ConnectionStatistics} bean installed on the connector ({@link
 * #METRIC_JETTY_CONNECTIONS_ACTIVE}). <b>These five are registered against the LIVE, per-instance Jetty
 * objects THIS {@link #prepare} call just built</b> — unlike {@link
 * org.kekrop.web.core.server.RequestDispatchHandler}'s own {@code http.server.requests.active}/WebSocket
 * open-connection gauges (JVM-wide counters, deliberately, precisely to sidestep this), a genuinely NEW
 * {@code QueuedThreadPool}/{@code ConnectionStatistics} exists after every restart, so re-registering the
 * SAME metric name on a second {@code prepare()} call runs straight into {@code KekropMetrics#gauge}'s
 * own documented "same name/tags identity keeps the FIRST supplier" contract: the gauge keeps reading
 * the FIRST-ever server's now possibly-stopped thread pool/connection count, never a later restart's.
 * This is the identical, already-accepted limitation {@code ConnectionPool}'s own {@code DEFAULT_POOL_NAME}
 * gauges carry in {@code kekrop-database-core} — production runs exactly one {@code
 * kekrop-web} runtime per JVM (see the {@code CURRENT} anchor), so the FIRST
 * supplier IS the only one that ever mattered; a test suite that starts and stops more than one {@link
 * KekropWeb} in the same JVM is the one place this is observable, which is why no test in this module
 * asserts an EXACT value for these five — only that their metric NAMES are present (see {@code WEB-CORE-METRICS-7}).
 */
public final class KekropWeb implements AutoCloseable {

    private static final @NotNull KekropLogger LOG = KekropLogger.getLogger(KekropWeb.class);

    private static final @NotNull String METRIC_JETTY_THREADS_SIZE = "jetty.threads.size";
    private static final @NotNull String METRIC_JETTY_THREADS_BUSY = "jetty.threads.busy";
    private static final @NotNull String METRIC_JETTY_THREADS_IDLE = "jetty.threads.idle";
    private static final @NotNull String METRIC_JETTY_THREADS_QUEUE = "jetty.threads.queue";
    private static final @NotNull String METRIC_JETTY_CONNECTIONS_ACTIVE =
            "jetty.connections.active";

    /**
     * The fixed path the generated OpenAPI document is served at when {@link
     * org.kekrop.web.core.config.KekropWebConfig#apiDocumentServedOverHttp()} is {@code true} — never
     * configurable, and never the same as {@code META-INF/kekrop/openapi/} (the classpath resource
     * PREFIX {@link ApiDocumentAssembler} scans, one fragment per controller × verb). The
     * {@code kekrop}-namespaced first segment mirrors that same internal prefix's own convention,
     * deliberately, so this framework's own reserved paths are recognizable at a glance and collide with
     * an ordinary consumer route only by a genuinely unlikely coincidence.
     */
    public static final @NotNull String OPENAPI_DOCUMENT_PATH = "/kekrop/openapi.json";

    /**
     * The fixed path the generated AsyncAPI document is served at when {@link
     * org.kekrop.web.core.config.KekropWebConfig#apiDocumentServedOverHttp()} is {@code true} — the
     * socket half's sibling of {@link #OPENAPI_DOCUMENT_PATH}, gated by the SAME flag (no second flag),
     * never configurable, and never the same as {@code META-INF/kekrop/asyncapi/} (the classpath
     * resource PREFIX {@link ApiDocumentAssembler} scans, one fragment per {@code @Socket} class).
     * The {@code kekrop}-namespaced first segment mirrors {@link #OPENAPI_DOCUMENT_PATH}'s own
     * convention.
     */
    public static final @NotNull String ASYNCAPI_DOCUMENT_PATH = "/kekrop/asyncapi.json";

    /**
     * The fixed deadline on reading a request's line and header block, from that request's first byte
     * (WEB-CORE-SERVER-12): no configuration key, no public API.
     */
    static final @NotNull Duration REQUEST_HEAD_DEADLINE = Duration.ofSeconds(20);

    /**
     * The one currently-running instance {@link #address(String)} resolves against — set at the end of
     * {@link #prepare}, cleared at {@link #stop()}. A single global anchor, not a named registry like
     * {@code KekropDatabase}'s own: this framework has no concept of more than one {@code kekrop-web}
     * runtime per JVM, and {@code KekropWeb.address(...)} is written as a
     * bare static call with no name to disambiguate by.
     */
    private static final @NotNull AtomicReference<@Nullable KekropWeb> CURRENT =
            new AtomicReference<>();

    private final @NotNull Server server;
    private final @NotNull ServerConnector connector;
    private final @NotNull SocketConnectionRegistry socketRegistry;

    private KekropWeb(
            @NotNull Server server,
            @NotNull ServerConnector connector,
            @NotNull SocketConnectionRegistry socketRegistry) {
        this.server = server;
        this.connector = connector;
        this.socketRegistry = socketRegistry;
    }

    /**
     * Prepares and immediately opens a {@code kekrop-web} runtime, logging through {@link KekropLogger}
     * (WEB-CORE-LOG-1).
     *
     * @param config this runtime's configuration, never {@code null}
     * @return the running instance, never {@code null}
     * @throws KekropWebCoreException if the server fails to start (see {@link #open()})
     * @throws org.kekrop.web.core.route.DuplicateRouteException as for {@link #prepare(KekropWebConfig)}
     * @throws org.kekrop.web.core.route.DuplicatePathVariableException as for {@link #prepare(KekropWebConfig)}
     * @throws org.kekrop.web.core.route.DuplicateSocketAddressException as for {@link #prepare(KekropWebConfig)}
     */
    public static @NotNull KekropWeb start(@NotNull KekropWebConfig config) {
        return start(config, REQUEST_HEAD_DEADLINE);
    }

    /**
     * {@link #start(KekropWebConfig)} with the request-head deadline replaced - package-visible for this
     * module's own tests only (WEB-CORE-SERVER-12: production has the one fixed value).
     */
    static @NotNull KekropWeb start(
            @NotNull KekropWebConfig config, @NotNull Duration requestHeadDeadline) {
        KekropWeb web =
                prepare(
                        config,
                        Thread.currentThread().getContextClassLoader(),
                        requestHeadDeadline,
                        RequestDispatchHandler.DRAIN_DEADLINE);
        web.open();
        return web;
    }

    /**
     * Discovers every registered route and builds the Jetty server, without opening the port yet — see
     * the class Javadoc for why this is a separate step from {@link #open}. The current thread's context
     * class loader is used for {@link KekropWebRouteRegistrar} discovery. Logs through {@link KekropLogger}
     * (WEB-CORE-LOG-1).
     *
     * @param config this runtime's configuration, never {@code null}
     * @return the prepared, not-yet-listening instance, never {@code null}
     * @throws org.kekrop.web.core.route.DuplicateRouteException if two discovered registrars, or a
     *         registrar and a served API-document path, register the same (normalized) path and verb
     * @throws org.kekrop.web.core.route.DuplicatePathVariableException if a registered path template
     *         names the same placeholder twice
     * @throws org.kekrop.web.core.route.DuplicateSocketAddressException if two discovered socket
     *         registrars register the same (normalized) address
     */
    public static @NotNull KekropWeb prepare(@NotNull KekropWebConfig config) {
        return prepare(config, Thread.currentThread().getContextClassLoader());
    }

    /**
     * {@link #prepare(KekropWebConfig)} with an explicit class loader for {@link
     * KekropWebRouteRegistrar} discovery — package-visible for this module's own tests, which register a
     * test fixture registrar without needing it visible on every consumer's own classpath.
     */
    static @NotNull KekropWeb prepare(
            @NotNull KekropWebConfig config, @NotNull ClassLoader classLoader) {
        return prepare(
                config, classLoader, REQUEST_HEAD_DEADLINE, RequestDispatchHandler.DRAIN_DEADLINE);
    }

    /**
     * {@link #start(KekropWebConfig)} with the total deadline of the unread-content drain (WEB-CORE-DISPATCH-17)
     * set to {@code drainDeadline} instead of the fixed production value - package-visible for this module's own
     * tests only, which cannot wait 30 s.
     */
    static @NotNull KekropWeb startWithDrainDeadline(
            @NotNull KekropWebConfig config, @NotNull Duration drainDeadline) {
        KekropWeb web =
                prepare(
                        config,
                        Thread.currentThread().getContextClassLoader(),
                        REQUEST_HEAD_DEADLINE,
                        drainDeadline);
        web.open();
        return web;
    }

    private static @NotNull KekropWeb prepare(
            @NotNull KekropWebConfig config,
            @NotNull ClassLoader classLoader,
            @NotNull Duration requestHeadDeadline,
            @NotNull Duration drainDeadline) {
        Set<KekropWebRouteRegistrar> registrars = discoverRegistrars(classLoader);
        RouteTable<KekropWebHandler> routes = buildRoutes(registrars, config, classLoader);
        CorsPolicy cors = new CorsPolicy(config, declaredHeaderNames(registrars));
        SocketOriginPolicy socketOriginPolicy = new SocketOriginPolicy(cors);
        SocketAddressTable<KekropSocketHandler> sockets = discoverSockets(classLoader);
        SocketConnectionRegistry socketRegistry = new SocketConnectionRegistry();
        // Built once, here, from KekropWebConfig#trustedProxies() and shared by
        // both the HTTP and socket dispatch handlers below - never re-parsed per request.
        TrustedProxyResolver trustedProxyResolver =
                new TrustedProxyResolver(config.trustedProxies());

        // Jetty limits, all configurable - every one of them defaults to
        // Jetty's own current out-of-the-box value, so a consumer supplying no kekrop.properties at
        // all
        // sees no behaviour change (KekropWebConfig's own DEFAULT_* constants, WEB-CORE-CONFIG-2's
        // "no config file at
        // all" guarantee extended to these five members).
        QueuedThreadPool threadPool =
                new QueuedThreadPool(config.maxThreads(), config.minThreads());
        Server server = new Server(threadPool);
        HttpConfiguration httpConfiguration = new HttpConfiguration();
        httpConfiguration.setRequestHeaderSize(config.maxHeaderSizeBytes());
        httpConfiguration.addCustomizer(new RequestHeadDeadline());
        ServerConnector connector =
                RequestHeadDeadline.newConnector(server, httpConfiguration, requestHeadDeadline);
        connector.setPort(config.port());
        connector.setIdleTimeout(config.idleTimeoutSeconds() * 1000L);
        server.addConnector(connector);
        if (config.maxConnections() > 0) {
            // 0 means "no limit" (Jetty's own default) - installing a NetworkConnectionLimit at all
            // is
            // itself the opt-in, per KekropWebConfig#maxConnections()'s own Javadoc.
            // ConnectionLimit
            // itself is deprecated for removal since Jetty 12.0.24 in favour of this replacement -
            // same
            // constructor shape, same accept-pausing behaviour at the configured cap.
            server.addBean(new NetworkConnectionLimit(config.maxConnections(), server));
        }

        // Jetty metrics, through the kekrop-metrics API only - never
        // a Micrometer type here (see this class's own Javadoc for the "first supplier wins" caveat
        // this
        // registration deliberately accepts, the same one ConnectionPool's own DEFAULT_POOL_NAME
        // gauges
        // accept in kekrop-database-core, WEB-CORE-METRICS-7). ConnectionStatistics
        // is a plain Connection.Listener bean Jetty itself calls back on open/close; installing it
        // on the
        // connector is the ordinary Jetty idiom for a live connection count, never a value this
        // module
        // tracks by hand.
        ConnectionStatistics connectionStatistics = new ConnectionStatistics();
        connector.addBean(connectionStatistics);
        KekropMetrics.gauge(METRIC_JETTY_THREADS_SIZE, threadPool::getThreads);
        KekropMetrics.gauge(METRIC_JETTY_THREADS_BUSY, threadPool::getBusyThreads);
        KekropMetrics.gauge(METRIC_JETTY_THREADS_IDLE, threadPool::getIdleThreads);
        KekropMetrics.gauge(METRIC_JETTY_THREADS_QUEUE, threadPool::getQueueSize);
        KekropMetrics.gauge(METRIC_JETTY_CONNECTIONS_ACTIVE, connectionStatistics::getConnections);

        // The socket half shares this same server and port:
        // WebSocketUpgradeHandler intercepts only a genuine WebSocket handshake and falls through
        // to the
        // nested RequestDispatchHandler for everything else - see SocketDispatchHandler's own
        // Javadoc
        // for why a single catch-all "/*" mapping here is safe rather than a routing hazard.
        WebSocketUpgradeHandler webSocketHandler =
                WebSocketUpgradeHandler.from(
                        server,
                        container ->
                                container.addMapping(
                                        "/*",
                                        new SocketDispatchHandler(
                                                sockets,
                                                socketRegistry,
                                                socketOriginPolicy,
                                                config,
                                                trustedProxyResolver)));
        RequestDispatchHandler dispatchHandler =
                new RequestDispatchHandler(
                        routes, config, cors, trustedProxyResolver, drainDeadline);
        if (config.minRequestDataRateBytesPerSecond() > 0) {
            // The minimum request body data rate (WEB-CORE-BODY-6), around the HTTP dispatch only:
            // a WebSocket
            // handshake carries no body. Neither HttpConfiguration#setMinRequestDataRate (not
            // enforced by Jetty
            // 12.0.39) nor Jetty's MinimumDataRateHandler (cuts a small body read a few ms after
            // the headers)
            // meets the requirement, see MinimumRequestDataRateHandler. 0 installs nothing.
            webSocketHandler.setHandler(
                    new MinimumRequestDataRateHandler(
                            dispatchHandler, config.minRequestDataRateBytesPerSecond()));
        } else {
            webSocketHandler.setHandler(dispatchHandler);
        }
        server.setHandler(webSocketHandler);

        KekropWeb web = new KekropWeb(server, connector, socketRegistry);
        CURRENT.set(web);
        return web;
    }

    private static @NotNull Set<KekropWebRouteRegistrar> discoverRegistrars(
            @NotNull ClassLoader classLoader) {
        Set<KekropWebRouteRegistrar> registrars = new LinkedHashSet<>();
        for (KekropWebRouteRegistrar registrar :
                ServiceLoader.load(KekropWebRouteRegistrar.class, classLoader)) {
            registrars.add(registrar);
        }
        return registrars;
    }

    private static @NotNull RouteTable<KekropWebHandler> buildRoutes(
            @NotNull Set<KekropWebRouteRegistrar> registrars,
            @NotNull KekropWebConfig config,
            @NotNull ClassLoader classLoader) {
        RouteTable.Builder<KekropWebHandler> builder = RouteTable.builder();
        for (KekropWebRouteRegistrar registrar : registrars) {
            registrar.register(builder);
        }
        // Registered into the SAME builder every discovered registrar already contributed to, and
        // BEFORE build() closes the table - so a
        // consumer registering either identical path hits the ordinary DuplicateRouteException from
        // RouteTable.Builder#route(...) itself, never a silent shadow in either direction (see this
        // class's own Javadoc). One flag gates both documents.
        if (config.apiDocumentServedOverHttp()) {
            builder.route(
                    OPENAPI_DOCUMENT_PATH,
                    HttpVerb.GET,
                    openApiDocumentHandler(
                            classLoader, config.apiDocumentTitle(), config.apiDocumentVersion()));
            builder.route(
                    ASYNCAPI_DOCUMENT_PATH,
                    HttpVerb.GET,
                    asyncApiDocumentHandler(
                            classLoader, config.apiDocumentTitle(), config.apiDocumentVersion()));
        }
        return builder.build();
    }

    /**
     * Builds the {@link KekropWebHandler} served at {@link #OPENAPI_DOCUMENT_PATH}.
     *
     * <p><b>The merge runs exactly ONCE, here, at {@link #prepare} time ({@code WEB-CORE-DOCUMENT-13}).</b> The
     * fragments {@link ApiDocumentAssembler} scans the classpath for are written once, at build
     * time, and cannot change while this process runs, so re-scanning and re-merging on every
     * request would only spend cycles reproducing identical bytes. The assembled result is captured once
     * in this method's own local and the returned handler is a closure over it — never re-invoking
     * {@link ApiDocumentAssembler} per request.
     *
     * <p><b>A merge failure at startup does not abort {@link #prepare} and does not take the rest of the
     * server down</b> — the generated documentation is a convenience, not load-bearing for the rest of
     * the application, so a broken document must not take the whole server down. The failure is logged in
     * full through {@link KekropLogger}, and the route is still registered rather than left out: every
     * request to {@link #OPENAPI_DOCUMENT_PATH} then answers a plain {@code 500} via {@link
     * ProblemDetails#internalServerError()}, leaking no internal detail, the same "log in full, leak
     * nothing" discipline {@link RequestDispatchHandler} applies to every other unrecognized failure
     * (WEB-CORE-DISPATCH-4). Leaving the route out would turn "the document is broken" into "the document
     * silently vanished" (an ordinary {@code 404}), a worse diagnostic for whoever operates the deployment
     * than an explicit {@code 500} at a path known to exist.
     *
     * @param classLoader the class loader {@link ApiDocumentAssembler} scans for fragments, never
     *                    {@code null}
     * @param title       the {@code info.title} from the configuration (WEB-CORE-CONFIG-14), never {@code null}
     * @param version     the {@code info.version} from the configuration, never {@code null}
     * @return the handler to register at {@link #OPENAPI_DOCUMENT_PATH}, never {@code null}
     */
    private static @NotNull KekropWebHandler openApiDocumentHandler(
            @NotNull ClassLoader classLoader, @NotNull String title, @NotNull String version) {
        byte[] document;
        try {
            document = ApiDocumentAssembler.assembleOpenApi(classLoader, title, version);
        } catch (ApiDocumentMergeException failure) {
            LOG.warn(
                    "Failed to assemble the OpenAPI document at startup -- "
                            + OPENAPI_DOCUMENT_PATH
                            + " will answer 500 for every request until the fragments are fixed and this "
                            + "application is restarted:\n"
                            + stackTraceOf(failure));
            return (request, response) ->
                    response.writeProblem(ProblemDetails.internalServerError());
        }
        return (request, response) -> {
            response.status(200);
            response.writeRawJson(document);
        };
    }

    /**
     * Builds the {@link KekropWebHandler} served at {@link #ASYNCAPI_DOCUMENT_PATH} — the
     * sibling of {@link #openApiDocumentHandler(ClassLoader, String, String)}, mirroring its own mechanics
     * exactly (once-only assembly at {@link #prepare} time, a merge failure logged in full without
     * aborting {@code prepare} or leaving the route unregistered — see that method's own Javadoc for the
     * full reasoning, {@code WEB-CORE-DOCUMENT-13}).
     *
     * @param classLoader the class loader {@link ApiDocumentAssembler} scans for fragments, never
     *                    {@code null}
     * @param title       the {@code info.title} from the configuration (WEB-CORE-CONFIG-14), never {@code null}
     * @param version     the {@code info.version} from the configuration, never {@code null}
     * @return the handler to register at {@link #ASYNCAPI_DOCUMENT_PATH}, never {@code null}
     */
    private static @NotNull KekropWebHandler asyncApiDocumentHandler(
            @NotNull ClassLoader classLoader, @NotNull String title, @NotNull String version) {
        byte[] document;
        try {
            document = ApiDocumentAssembler.assembleAsyncApi(classLoader, title, version);
        } catch (ApiDocumentMergeException failure) {
            LOG.warn(
                    "Failed to assemble the AsyncAPI document at startup -- "
                            + ASYNCAPI_DOCUMENT_PATH
                            + " will answer 500 for every request until the fragments are fixed and this "
                            + "application is restarted:\n"
                            + stackTraceOf(failure));
            return (request, response) ->
                    response.writeProblem(ProblemDetails.internalServerError());
        }
        return (request, response) -> {
            response.status(200);
            response.writeRawJson(document);
        };
    }

    private static @NotNull String stackTraceOf(@NotNull Throwable failure) {
        StringWriter buffer = new StringWriter();
        failure.printStackTrace(new PrintWriter(buffer));
        return buffer.toString();
    }

    private static @NotNull SocketAddressTable<KekropSocketHandler> discoverSockets(
            @NotNull ClassLoader classLoader) {
        SocketAddressTable.Builder<KekropSocketHandler> builder = SocketAddressTable.builder();
        for (KekropSocketRouteRegistrar registrar :
                ServiceLoader.load(KekropSocketRouteRegistrar.class, classLoader)) {
            registrar.register(builder);
        }
        return builder.build();
    }

    /**
     * A handle to every connection open on {@code address} and not closed by the server — the
     * service behind {@code @ToAddress} and an unsolicited, out-of-band send alike ({@code
     * KekropWeb.address("/game/" + cid).send(event)}).
     *
     * @param address the socket address, in the same normalized form a connect path resolves to (see
     *                {@link SocketAddressTable#canonicalAddress(String)}); never {@code null}
     * @return a handle sending to whatever is currently connected there, never {@code null}
     * @throws NullPointerException   if {@code address} is {@code null}
     * @throws KekropWebCoreException if no {@code kekrop-web} runtime is currently running
     */
    public static @NotNull KekropSocketAddress address(@NotNull String address) {
        Objects.requireNonNull(address, "address must not be null");
        KekropWeb current = CURRENT.get();
        if (current == null) {
            throw new KekropWebCoreException(
                    "No kekrop-web runtime is currently running -- call KekropWeb.start(...) or KekropWeb.prepare(...) first.");
        }
        return new KekropSocketAddress(
                SocketAddressTable.canonicalAddress(address), current.socketRegistry);
    }

    /**
     * Aggregates every discovered registrar's own {@link KekropWebRouteRegistrar#declaredHeaderNames()}
     * into this runtime's single CORS allowed-headers set — the same
     * {@code ServiceLoader}-discovered set {@link #buildRoutes} already reads, so a controller's header
     * declaration never needs its own discovery pass.
     */
    private static @NotNull Set<String> declaredHeaderNames(
            @NotNull Set<KekropWebRouteRegistrar> registrars) {
        Set<String> headerNames = new LinkedHashSet<>();
        for (KekropWebRouteRegistrar registrar : registrars) {
            headerNames.addAll(registrar.declaredHeaderNames());
        }
        return headerNames;
    }

    /**
     * Binds the configured port and starts accepting connections. Called by {@link #start} for the
     * direct path; {@code KekropWebModule} calls this from its own {@code started()} instead
     * (see the class Javadoc).
     *
     * @throws KekropWebCoreException if the underlying server fails to start — a port already bound by
     *                                 another listener is called out by name and port (see
     *                                 {@link #startFailureMessage}), never surfaced as a bare wrapped
     *                                 {@link BindException}
     */
    public void open() {
        try {
            server.start();
        } catch (Exception failure) {
            throw new KekropWebCoreException(startFailureMessage(failure), failure);
        }
        LOG.info("kekrop-web listening on port " + connector.getLocalPort() + ".");
    }

    /**
     * Builds an addressed failure message for {@link #open()} (verified against the actual
     * exception this raises, rather than assumed bare): a bind collision (the configured port already in
     * use, {@link BindException} anywhere in the cause chain) names the port and the two most likely
     * collision shapes — a manual {@link #start(KekropWebConfig)}/{@link #open()} call running together
     * with the {@code kekrop-lifecycle} loader's {@code KekropWebModule} configured for the same port, or
     * another, unrelated process already listening on it — rather than a bare wrapped {@code
     * BindException}. Every other startup failure keeps the original, generic message; its own cause
     * chain (still attached) carries the detail.
     */
    private @NotNull String startFailureMessage(@NotNull Throwable failure) {
        if (isBindFailure(failure)) {
            return "kekrop-web failed to start: port "
                    + connector.getPort()
                    + " is already bound. This "
                    + "usually means kekrop-web was started twice on the same port - for example a manual "
                    + "KekropWeb.start(config)/open() call running together with the kekrop-lifecycle "
                    + "loader's KekropWebModule configured for the same port - or that another, unrelated "
                    + "process is already listening on it.";
        }
        return "kekrop-web failed to start.";
    }

    private static boolean isBindFailure(@NotNull Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof BindException) {
                return true;
            }
        }
        return false;
    }

    /**
     * The actual TCP port this runtime is listening on — the configured value, or the OS-assigned port
     * when {@link KekropWebConfig#port()} was {@code 0}. Only meaningful after {@link #open} has run.
     *
     * @return the bound port
     */
    public int port() {
        return connector.getLocalPort();
    }

    /**
     * Stops accepting connections and releases the underlying server's resources. Also clears this
     * instance from {@link #address(String)}'s own static access, if it is still the current one — a
     * later {@link #prepare} always wins over this, never the reverse, so stopping an instance that has
     * already been superseded by a newer one never clobbers that newer instance's own registration.
     *
     * <p><b>The stop is immediate, not graceful</b> (WEB-CORE-SERVER-11): no stop timeout or graceful
     * shutdown is configured, so an in-flight response is aborted rather than awaited and every open
     * WebSocket connection is dropped without a close handshake. {@code stop()} returns once the Jetty
     * server has stopped.
     *
     * <p><b>The anchor is cleared AFTER {@code server.stop()} returns, never before</b> ({@link
     * #address(String)} is the sole reason this ordering matters, since nothing else reads the anchor).
     * A handler thread still running while {@code server.stop()} is under way could call
     * {@link #address(String)}, find the anchor already cleared and throw a spurious
     * {@link KekropWebCoreException}. {@link org.eclipse.jetty.server.Server#stop()} does not return until
     * every thread it owns has finished its request, so by the time this method reaches the {@code finally}
     * below, no in-flight call to {@link #address(String)} can still be resolving against this instance.
     *
     * @throws KekropWebCoreException if the underlying server fails to stop cleanly
     */
    public void stop() {
        try {
            server.stop();
        } catch (Exception failure) {
            throw new KekropWebCoreException("kekrop-web failed to stop cleanly.", failure);
        } finally {
            CURRENT.compareAndSet(this, null);
        }
    }

    /**
     * {@link AutoCloseable} bridge to {@link #stop()}, so a direct-path application may use
     * try-with-resources.
     */
    @Override
    public void close() {
        stop();
    }
}
