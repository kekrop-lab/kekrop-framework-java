package org.kekrop.reference;

import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;

/**
 * A lazily computed, exactly-once, thread-safe value (REFERENCE-LOADING-2). A failing supplier rethrows its
 * own exception on each access, and a successful one is never run a second time (REFERENCE-LOADING-3,
 * REFERENCE-LOADING-5).
 *
 * @param <T> the value type
 */
final class Once<T> {

    private final Supplier<T> supplier;
    private volatile T value;

    /**
     * Creates a holder that computes its value on the first successful {@link #get()}.
     *
     * @param supplier computes the value, never {@code null}
     * @throws NullPointerException if {@code supplier} is {@code null}
     */
    Once(@NotNull Supplier<T> supplier) {
        this.supplier = Objects.requireNonNull(supplier, "supplier");
    }

    /**
     * Returns the value, computing it on the first successful call.
     *
     * @return the value, never {@code null}
     * @throws NullPointerException if the supplier returns {@code null}; nothing is cached
     * @throws RuntimeException     whatever the supplier throws, on every call until one succeeds
     */
    @NotNull
    T get() {
        T local = value;
        if (local == null) {
            synchronized (this) {
                local = value;
                if (local == null) {
                    local = Objects.requireNonNull(supplier.get(), "supplier returned null");
                    value = local;
                }
            }
        }
        return local;
    }
}
