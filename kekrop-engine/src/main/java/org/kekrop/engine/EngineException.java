package org.kekrop.engine;

import java.io.Serial;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An unrecoverable, build-time engine failure.
 * <p>
 * It is <b>unchecked</b> on purpose (ENGINE-RUN-12): these are hard configuration or environment
 * failures discovered while the engine runs (a handler-discovery failure, an ordering cycle, a class-name
 * conflict, …) that propagate up and abort the build.
 * <p>
 * It is thrown, for example, by {@link HandlerLoader#load} to wrap a discovery failure (a
 * {@link java.util.ServiceConfigurationError}) into an engine-level exception that names the failing
 * stage while retaining the underlying error as its cause, and by {@link HandlerChain#of} when the
 * engine detects a misconfiguration itself — a duplicate {@code handles()}, an ordering cycle, or a
 * handler that violates the SPI — where there is no lower-level throwable to retain, via the
 * cause-less {@link #EngineException(String)} constructor.
 */
public class EngineException extends RuntimeException {

    /**
     * Pinned explicitly rather than left to the compiler: {@link RuntimeException} is {@link
     * java.io.Serializable}, so an implicit UID would be derived from the class shape and would change
     * silently on any edit to it. This class is never actually serialized (it is thrown and read as a
     * message), so the value carries no compatibility history — it exists to keep the declaration stable
     * and the strict-lint build ({@code -Xlint:all}) free of the {@code [serial]} warning.
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * Creates an engine exception with a message and the underlying cause.
     *
     * @param message a detailed description naming the violated stage / contract, never {@code null}
     * @param cause   the underlying failure being wrapped, may be {@code null} when there is none
     */
    public EngineException(@NotNull String message, @Nullable Throwable cause) {
        super(message, cause);
    }

    /**
     * Creates an engine exception with a message and no underlying cause.
     * <p>
     * Used for failures the engine detects itself rather than wraps — a duplicate {@code handles()}
     * or an ordering cycle found by {@link HandlerChain} before the run starts — where there is no
     * lower-level throwable to retain.
     *
     * @param message a detailed description naming the violated stage / contract, never {@code null}
     */
    public EngineException(@NotNull String message) {
        super(message);
    }
}
