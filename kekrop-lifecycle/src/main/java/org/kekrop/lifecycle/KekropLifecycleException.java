package org.kekrop.lifecycle;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An unrecoverable, unchecked failure of the runtime module lifecycle (LIFECYCLE-EXCEPTION-1).
 * <p>
 * Thrown by {@link KekropModuleLoader#load} for a discovery failure ({@link java.util.ServiceConfigurationError}),
 * by {@link KekropModuleChain#of} for a misconfigured ordering, and by {@link KekropLifecycle#start} to name
 * the module whose {@code init} or {@code started()} failed. In that last case the original failure is the
 * {@link #getCause() cause}, and a failure of a {@code stopping()} or {@code shutdown()} while rolling
 * back is attached via {@link #addSuppressed(Throwable)}, never replacing the original.
 */
public class KekropLifecycleException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler (precedent: {@code EngineException},
     * {@code KekropMissingRegistryEntryException}): this class is never actually serialized, so the
     * value carries no compatibility history — it exists only to keep the strict-lint build
     * ({@code -Xlint:all}) free of the {@code [serial]} warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates a lifecycle exception with a message and the underlying cause.
     *
     * @param message a detailed description naming the violated stage / contract, never {@code null}
     * @param cause   the underlying failure being wrapped, may be {@code null} when there is none
     */
    public KekropLifecycleException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }

    /**
     * Creates a lifecycle exception with a message and no underlying cause.
     * <p>
     * Used for failures the loader detects itself rather than wraps — a duplicate module class or an
     * ordering cycle found by {@link KekropModuleChain} before startup — where there is no lower-level
     * throwable to retain.
     *
     * @param message a detailed description naming the violated stage / contract, never {@code null}
     */
    public KekropLifecycleException(@NotNull String message) {
        super(message);
    }
}
