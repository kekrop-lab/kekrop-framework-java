package org.kekrop.database.core.changelog;

import java.util.Map;
import java.util.ServiceLoader;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The static, process-wide registry of {@link ChangeLog}s — one per {@link ChangeLog#databaseName()},
 * filled by {@link ChangeLogRegistrar} providers discovered via
 * {@link java.util.ServiceLoader}. See {@link ChangeLogRegistrar} for why registration here is
 * idempotent rather than duplicate-registration-fails-fast like {@link
 * org.kekrop.database.core.metadata.EntityRegistry}.
 *
 * <p>Not instantiable — every member is static. Thread-safe: the backing map is concurrent.
 */
public final class ChangeLogRegistry {

    private static final Map<String, ChangeLog> REGISTRY = new ConcurrentHashMap<>();

    private ChangeLogRegistry() {}

    /**
     * Registers {@code changeLog} under its {@link ChangeLog#databaseName()} — idempotent: a repeat
     * call for an already-registered database name is silently ignored (the first registration wins),
     * never an error (see {@link ChangeLogRegistrar} for why).
     *
     * @param changeLog the change log to register, never {@code null}
     * @throws NullPointerException if {@code changeLog} is {@code null}
     */
    public static void register(@NotNull ChangeLog changeLog) {
        REGISTRY.putIfAbsent(changeLog.databaseName(), changeLog);
    }

    /**
     * Discovers every {@link ChangeLogRegistrar} provider via {@link java.util.ServiceLoader} (default
     * context class loader) and invokes {@link ChangeLogRegistrar#registerAll()} on each, then returns
     * whatever is now registered for {@code databaseName} — {@code null} when no discovered provider
     * (or earlier direct {@link #register} call) declared a {@link ChangeLog} for it, meaning this
     * database has no change log and {@link ChangeLogRunner} is not invoked for it.
     *
     * @param databaseName the {@link ChangeLog#databaseName()} to resolve, never {@code null}
     * @return the registered {@link ChangeLog}, or {@code null} if none
     * @throws NullPointerException if {@code databaseName} is {@code null}
     * @throws java.util.ServiceConfigurationError if a discovered provider is malformed
     */
    public static @Nullable ChangeLog discoverAndResolve(@NotNull String databaseName) {
        for (ChangeLogRegistrar registrar : ServiceLoader.load(ChangeLogRegistrar.class)) {
            registrar.registerAll();
        }
        return REGISTRY.get(databaseName);
    }
}
