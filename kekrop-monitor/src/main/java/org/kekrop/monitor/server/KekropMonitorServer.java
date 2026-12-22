package org.kekrop.monitor.server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropRunningModules;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.monitor.KekropMonitorException;
import org.kekrop.monitor.config.KekropMonitorConfig;

/**
 * The {@code /health/live} / {@code /health/ready} / {@code /metrics} service port (MONITOR-SERVER-2): a
 * thin wrapper over the JDK's own {@link com.sun.net.httpserver.HttpServer}.
 *
 * <p>{@link #open} binds and starts immediately (MONITOR-MODULE-2). Readiness polling keeps one in-flight
 * check per module id, so that a hung module cannot pile up threads (MONITOR-READINESS-2,
 * MONITOR-READINESS-4); {@code GET /metrics} serves a fresh {@link KekropMetrics} scrape on every request
 * (MONITOR-METRICS-1, MONITOR-METRICS-2).
 */
public final class KekropMonitorServer {

    /** The fixed liveness path — a constant, never a configuration key. */
    public static final @NotNull String PATH_LIVE = "/health/live";

    /** The fixed readiness path — a constant, never a configuration key. */
    public static final @NotNull String PATH_READY = "/health/ready";

    /** The fixed metrics-scrape path — a constant, never a configuration key. */
    public static final @NotNull String PATH_METRICS = "/metrics";

    private static final @NotNull String CONTENT_TYPE = "application/json; charset=utf-8";

    private final @NotNull HttpServer httpServer;
    private final @NotNull ExecutorService httpExecutor;
    private final @NotNull ExecutorService checkExecutor;
    private final @NotNull Duration checkTimeout;
    private final @NotNull KekropRunningModules runningModules;

    /**
     * One in-flight {@link org.kekrop.lifecycle.KekropModule#ready()} call per module id, keyed by
     * {@link KekropRunningModules.Entry#id()}. A completed entry is replaced with a fresh check, atomically
     * with the read that decides whether to do so, by {@link #pollChecks} (MONITOR-READINESS-5).
     */
    private final @NotNull ConcurrentMap<String, CompletableFuture<Boolean>> inFlightChecks =
            new ConcurrentHashMap<>();

    private KekropMonitorServer(
            @NotNull HttpServer httpServer,
            @NotNull ExecutorService httpExecutor,
            @NotNull ExecutorService checkExecutor,
            @NotNull Duration checkTimeout,
            @NotNull KekropRunningModules runningModules) {
        this.httpServer = httpServer;
        this.httpExecutor = httpExecutor;
        this.checkExecutor = checkExecutor;
        this.checkTimeout = checkTimeout;
        this.runningModules = runningModules;
    }

    /**
     * Binds and immediately starts the service port described by {@code config}, serving
     * {@value #PATH_LIVE}, {@value #PATH_READY} and {@value #PATH_METRICS} against {@code
     * runningModules}.
     *
     * @param config         the resolved monitor configuration ({@link KekropMonitorConfig#enabled()}
     *                       is the caller's own concern — this method always opens a port), never
     *                       {@code null}
     * @param runningModules the live view of every module the lifecycle currently holds, polled by
     *                       {@value #PATH_READY}, never {@code null}
     * @return the opened server, never {@code null}
     * @throws KekropMonitorException if the port fails to bind (already in use, or an I/O failure); the two
     *                                executors created for the attempt are closed before it is thrown
     */
    public static @NotNull KekropMonitorServer open(
            @NotNull KekropMonitorConfig config, @NotNull KekropRunningModules runningModules) {
        ExecutorService httpExecutor = Executors.newVirtualThreadPerTaskExecutor();
        ExecutorService checkExecutor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress(config.port()), 0);
            KekropMonitorServer server =
                    new KekropMonitorServer(
                            httpServer,
                            httpExecutor,
                            checkExecutor,
                            Duration.ofSeconds(config.checkTimeoutSeconds()),
                            runningModules);
            httpServer.createContext("/", server::handle);
            httpServer.setExecutor(httpExecutor);
            httpServer.start();
            return server;
        } catch (IOException e) {
            httpExecutor.close();
            checkExecutor.close();
            throw new KekropMonitorException(
                    "Failed to open the kekrop-monitor service port " + config.port() + ".", e);
        }
    }

    /**
     * Reads back where the server landed, which matters when {@code monitor.port=0} asked the OS to pick.
     *
     * @return the port actually bound, never the requested {@code 0}
     */
    public int port() {
        return httpServer.getAddress().getPort();
    }

    /**
     * Stops accepting new connections, lets an in-flight exchange finish (no grace period beyond that:
     * {@code delay 0}), then releases the two executors this instance owns.
     */
    public void stop() {
        httpServer.stop(0);
        checkExecutor.close();
        httpExecutor.close();
    }

    private void handle(@NotNull HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            switch (path) {
                case PATH_LIVE -> handleLive(exchange);
                case PATH_READY -> handleReady(exchange);
                case PATH_METRICS -> handleMetrics(exchange);
                default -> respond(exchange, 404, "");
            }
        }
    }

    private void handleLive(@NotNull HttpExchange exchange) throws IOException {
        if (isNotGet(exchange)) {
            respond(exchange, 405, "");
            return;
        }
        respond(exchange, 200, "{\"status\":\"UP\"}");
    }

    private void handleReady(@NotNull HttpExchange exchange) throws IOException {
        if (isNotGet(exchange)) {
            respond(exchange, 405, "");
            return;
        }
        Map<String, Boolean> checks = pollChecks();
        boolean allUp = checks.values().stream().allMatch(Boolean::booleanValue);
        respond(exchange, allUp ? 200 : 503, toReadyBody(allUp, checks));
    }

    /**
     * Serves the {@link KekropMetrics} Prometheus scrape (MONITOR-METRICS-1, MONITOR-METRICS-4).
     */
    private void handleMetrics(@NotNull HttpExchange exchange) throws IOException {
        if (isNotGet(exchange)) {
            respond(exchange, 405, "");
            return;
        }
        String scrape;
        try {
            scrape = KekropMetrics.scrape();
        } catch (Throwable e) {
            respond(exchange, 500, "");
            return;
        }
        respond(exchange, 200, KekropMetrics.contentType(), scrape);
    }

    private static boolean isNotGet(@NotNull HttpExchange exchange) {
        return !"GET".equalsIgnoreCase(exchange.getRequestMethod());
    }

    /**
     * Ensures exactly one in-flight check per module id (starting a fresh one only when none is already
     * running), then waits on each up to {@link #checkTimeout}: a timeout, an interrupt, or the check
     * itself failing reports that one module DOWN for this probe, without touching the shared in-flight
     * state. A completed check is replaced atomically with the read via {@link ConcurrentMap#compute},
     * never by an asynchronous callback (MONITOR-READINESS-5).
     */
    private @NotNull Map<String, Boolean> pollChecks() {
        List<KekropRunningModules.Entry> entries = runningModules.entries();
        Map<String, CompletableFuture<Boolean>> checks = new LinkedHashMap<>(entries.size());
        for (KekropRunningModules.Entry entry : entries) {
            checks.put(
                    entry.id(),
                    inFlightChecks.compute(
                            entry.id(),
                            (id, existing) ->
                                    existing != null && !existing.isDone()
                                            ? existing
                                            : startCheck(entry)));
        }
        Map<String, Boolean> results = new LinkedHashMap<>(checks.size());
        for (Map.Entry<String, CompletableFuture<Boolean>> check : checks.entrySet()) {
            results.put(check.getKey(), await(check.getValue()));
        }
        return results;
    }

    private boolean await(@NotNull CompletableFuture<Boolean> future) {
        try {
            return future.get(checkTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            // Still running — left in inFlightChecks on purpose, never restarted
            // (MONITOR-READINESS-2).
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException e) {
            // Defensive only: startCheck's own task never completes exceptionally (see below).
            return false;
        }
    }

    /**
     * Starts a single module's {@code ready()} call on {@link #checkExecutor}. Never removes anything from
     * {@link #inFlightChecks} itself; replacing a completed entry is {@link #pollChecks}'s job.
     * <p>
     * Any {@link Throwable} from {@code ready()}, an {@link Error} included, reports {@code false}
     * (MONITOR-READINESS-6).
     */
    private @NotNull CompletableFuture<Boolean> startCheck(
            @NotNull KekropRunningModules.Entry entry) {
        return CompletableFuture.supplyAsync(
                () -> {
                    try {
                        return entry.ready();
                    } catch (Throwable e) {
                        return false;
                    }
                },
                checkExecutor);
    }

    private static @NotNull String toReadyBody(
            boolean allUp, @NotNull Map<String, Boolean> checks) {
        StringBuilder body = new StringBuilder();
        body.append("{\"status\":\"").append(allUp ? "UP" : "DOWN").append("\",\"checks\":{");
        boolean first = true;
        for (Map.Entry<String, Boolean> check : checks.entrySet()) {
            if (!first) {
                body.append(',');
            }
            first = false;
            body.append('"')
                    .append(escapeJson(check.getKey()))
                    .append("\":\"")
                    .append(check.getValue() ? "UP" : "DOWN")
                    .append('"');
        }
        body.append("}}");
        return body.toString();
    }

    /**
     * Minimal JSON string escaping for a module id embedded in the readiness body (MONITOR-HEALTH-4,
     * MONITOR-HEALTH-6).
     */
    private static @NotNull String escapeJson(@NotNull String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (c < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) c));
                    } else {
                        escaped.append(c);
                    }
                }
            }
        }
        return escaped.toString();
    }

    private static void respond(
            @NotNull HttpExchange exchange, int statusCode, @NotNull String body)
            throws IOException {
        respond(exchange, statusCode, CONTENT_TYPE, body);
    }

    private static void respond(
            @NotNull HttpExchange exchange,
            int statusCode,
            @NotNull String contentType,
            @NotNull String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 0) {
            exchange.getResponseHeaders().set("Content-Type", contentType);
        }
        exchange.sendResponseHeaders(statusCode, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream responseBody = exchange.getResponseBody()) {
                responseBody.write(bytes);
            }
        }
    }
}
