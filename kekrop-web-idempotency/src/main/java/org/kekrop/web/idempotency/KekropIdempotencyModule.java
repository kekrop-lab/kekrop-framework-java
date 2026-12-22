package org.kekrop.web.idempotency;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.KekropDatabaseModule;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.logger.KekropLogger;

/**
 * The lifecycle participant of the idempotency module. At startup, after the database module, it reads
 * the configuration (a bad value fails startup naming the key, WEB-IDEMPOTENCY-CONFIG-2) and opens the
 * store, which creates the table when it is absent (WEB-IDEMPOTENCY-TABLE-3).
 */
public final class KekropIdempotencyModule implements KekropModule {

    /** The module id. */
    public static final @NotNull String ID = "kekrop-web-idempotency";

    private static final KekropLogger LOG = KekropLogger.getLogger(KekropIdempotencyModule.class);

    /** The store the last successful {@code init} opened; {@code null} before it and after a failed one. */
    private static volatile @Nullable KekropIdempotencyStore store;

    /**
     * The store the module opened at startup (WEB-IDEMPOTENCY-MODULE-1). Wiring only: a generated route
     * wrapper needs no configuration of its own.
     *
     * @return the store
     * @throws KekropIdempotencyException if the module has not been initialised yet
     */
    public static @NotNull KekropIdempotencyStore store() {
        KekropIdempotencyStore opened = store;
        if (opened == null) {
            throw new KekropIdempotencyException(
                    "The module '"
                            + ID
                            + "' is not initialised yet, so its store "
                            + "is not open: a route used the idempotency store before the startup order reached this "
                            + "module (it starts after the database module).");
        }
        return opened;
    }

    @Override
    public @NotNull String id() {
        return ID;
    }

    @Override
    public @NotNull Set<Class<? extends KekropModule>> after() {
        return Set.of(KekropDatabaseModule.class);
    }

    /**
     * Reads the configuration and opens the store, as the class description says.
     *
     * @param registry the module registry, never {@code null}
     * @throws KekropIdempotencyException if a configuration value is bad or the table name is not a safe
     *                                    identifier
     * @throws org.kekrop.database.KekropDatabaseException if the database is not open or the table cannot be
     *                                    created
     */
    @Override
    public void init(@NotNull KekropModuleRegistry registry) {
        init(registry, getClass().getClassLoader(), System.getenv());
    }

    /** {@link #init(KekropModuleRegistry)} with an explicit class loader and environment, for tests. */
    void init(
            @NotNull KekropModuleRegistry registry,
            @NotNull ClassLoader classLoader,
            @NotNull Map<String, String> environment) {
        Objects.requireNonNull(registry, "registry");
        // A failed initialisation leaves no store behind, not even one an earlier init opened.
        store = null;
        KekropIdempotencyConfig config =
                KekropIdempotencyConfigLoader.load(classLoader, environment);
        store = KekropIdempotencyStore.open(config);
        LOG.info(
                "Idempotency store ready (database "
                        + (config.databaseName() == null
                                ? "default"
                                : "'" + config.databaseName() + "'")
                        + ", wait timeout "
                        + config.waitTimeoutSeconds()
                        + " s, cleanup every "
                        + config.cleanupIntervalMinutes()
                        + " min).");
    }
}
