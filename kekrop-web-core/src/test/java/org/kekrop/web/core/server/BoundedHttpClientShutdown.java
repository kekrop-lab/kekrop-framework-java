package org.kekrop.web.core.server;

import java.net.http.HttpClient;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;

/**
 * Test teardown for a {@link HttpClient}: {@code HttpClient.close()} blocks until every in-flight
 * request and WebSocket exchange finishes, so a connection left half-open hangs the whole test class.
 * This stops the client with a bounded wait instead and fails with a clear message when it does not
 * terminate.
 */
final class BoundedHttpClientShutdown {

    private static final Duration TERMINATION_TIMEOUT = Duration.ofSeconds(5);

    private BoundedHttpClientShutdown() {}

    static void shutdown(@NotNull HttpClient client) throws InterruptedException {
        client.shutdownNow();
        if (!client.awaitTermination(TERMINATION_TIMEOUT)) {
            throw new AssertionError(
                    "HttpClient did not terminate within "
                            + TERMINATION_TIMEOUT.toSeconds()
                            + " s after shutdownNow(); a connection is still in flight");
        }
    }
}
