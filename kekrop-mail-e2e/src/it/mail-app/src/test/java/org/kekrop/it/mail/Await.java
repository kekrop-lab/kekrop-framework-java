package org.kekrop.it.mail;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

import org.jetbrains.annotations.NotNull;

/**
 * Polls a probe against a real service until it yields a value. Delivery is asynchronous (the sender runs on
 * its own thread), so every assertion about an arrival waits for it here and fails with a message naming
 * what never happened.
 */
final class Await {

    /** Generous against a loaded CI runner; a healthy run needs a couple of poll intervals (1 s each). */
    static final @NotNull Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);

    private static final long POLL_MILLIS = 100;

    private Await() {
    }

    static <T> @NotNull T until(@NotNull String what, @NotNull Supplier<Optional<T>> probe) {
        long deadline = System.nanoTime() + DEFAULT_TIMEOUT.toNanos();
        while (true) {
            Optional<T> value = probe.get();
            if (value.isPresent()) {
                return value.get();
            }
            if (System.nanoTime() >= deadline) {
                throw new AssertionError("Timed out after " + DEFAULT_TIMEOUT.toSeconds() + " s waiting for: " + what);
            }
            try {
                Thread.sleep(POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for: " + what, e);
            }
        }
    }
}
