package org.kekrop.it.loader.app;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.monitor.KekropMonitorModule;

/**
 * Shared HTTP plumbing for {@code kekrop-monitor}'s own {@code /health/*} endpoints
 * — every {@code *IT} in this module that talks to the loader-started app's service port goes
 * through here, rather than each carrying its own copy of {@link HttpClient}/{@link HttpRequest}
 * boilerplate. Mirrors {@code kekrop-monitor}'s own {@code KekropMonitorEndToEndTest} harness (Task
 * oracle), adapted to a REAL {@link org.kekrop.lifecycle.KekropLifecycle#start} run instead of a
 * hand-driven {@link KekropMonitorModule} instance.
 */
final class HealthProbe {

    private static final @NotNull HttpClient HTTP_CLIENT = HttpClient.newHttpClient();

    private HealthProbe() {
    }

    /**
     * Finds a currently-free TCP port for the one scenario that needs a known port BEFORE the monitor
     * opens it (scenario: the test must know the port to poll while
     * {@link org.kekrop.lifecycle.KekropLifecycle#start} is still blocked inside a later module's own
     * {@code init}) — the same accepted, standard "find a free port" race {@code kekrop-monitor}'s own
     * {@code KekropMonitorEndToEndTest#freePort} already uses for the identical reason.
     */
    static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    /**
     * Finds {@link KekropMonitorModule} in {@code handle}'s own startup order and reads back the port it
     * actually bound — the only way to learn where an ephemeral ({@code monitor.port=0}) service port
     * landed, since the module instance itself is never handed to the caller by {@link
     * org.kekrop.lifecycle.KekropLifecycle#start} directly.
     */
    static int boundMonitorPort(@NotNull KekropLifecycleHandle handle) {
        return handle.startupOrder().stream()
                .filter(KekropMonitorModule.class::isInstance)
                .map(KekropMonitorModule.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "KekropMonitorModule was not found in the lifecycle's own startup order."))
                .boundPort()
                .orElseThrow(() -> new AssertionError(
                        "KekropMonitorModule.boundPort() was empty — monitor.enabled must be true here."));
    }

    static @NotNull HttpResponse<String> get(int port, @NotNull String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Polls {@code path} on {@code port} until its status code equals {@code expectedStatus} or {@code
     * timeout} elapses, returning the last response either way — never silently swallowing a timeout: the
     * caller's own assertion against the returned (possibly still-wrong) status code is what reports the
     * failure, with the real last-observed body attached rather than a bespoke timeout message.
     */
    static @NotNull HttpResponse<String> pollUntilStatus(int port, @NotNull String path, int expectedStatus,
                                                          @NotNull Duration timeout) throws Exception {
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        HttpResponse<String> last = get(port, path);
        while (last.statusCode() != expectedStatus && System.nanoTime() < deadlineNanos) {
            Thread.sleep(100);
            last = get(port, path);
        }
        return last;
    }
}
