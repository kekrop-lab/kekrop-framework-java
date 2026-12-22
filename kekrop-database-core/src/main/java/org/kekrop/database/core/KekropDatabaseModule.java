package org.kekrop.database.core;

import java.sql.Connection;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.database.core.config.KekropDatabaseConfigLoader;
import org.kekrop.lifecycle.KekropMissingRegistryEntryException;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;

/**
 * The database's lifecycle participant: {@code kekrop-database-core} declared as an <b>ordinary</b>
 * {@link KekropModule} in the runtime lifecycle SPI, exactly the way a consumer's own module declares
 * itself — no privileged wiring and no special-casing ahead of any other module.
 *
 * <p>Ordering: {@code DATABASE-CORE-MODULE-1}.
 *
 * <p><b>{@link #init}: config, and an optional injected {@link DataSource}.</b> {@link #init} reads a
 * {@link KekropDatabaseConfig} (a registry entry always wins when present) and an <i>optional</i>
 * {@link DataSource} entry: when the application put one in, {@link KekropDatabase#open(DataSource,
 * KekropDatabaseConfig)} is used (the injected-pool path); otherwise {@link
 * KekropDatabase#open(KekropDatabaseConfig)} builds and owns the pool itself. An injected {@link
 * DataSource} is never closed by {@link #shutdown}, exactly as {@code open(dataSource, cfg)} never
 * closes it. Presence of the {@link DataSource} entry is tested via {@link
 * KekropModuleRegistry#tryGet tryGet}, the registry's explicit optional read — never by attempting a
 * required read and catching {@link KekropMissingRegistryEntryException} as an absence signal.
 *
 * <p>Config resolution: {@code DATABASE-CORE-MODULE-3}.
 *
 * <p>Shutdown: {@code DATABASE-CORE-MODULE-5}.
 *
 * <p>Coexistence with the manual path: {@code DATABASE-CORE-MODULE-6}.
 *
 * <p>Instantiated by the lifecycle through its implicit public no-arg constructor; it holds no state
 * until {@link #init}.
 */
public final class KekropDatabaseModule implements KekropModule {

    /**
     * This module's identity — used to address the required {@link KekropDatabaseConfig} lookup (the
     * optional {@link DataSource} lookup takes no such argument, see {@link KekropModuleRegistry#tryGet
     * tryGet}) and in the lifecycle's startup/shutdown log lines.
     */
    public static final @NotNull String ID = "kekrop-database";

    /**
     * The fixed timeout (seconds) {@link #ready} passes to {@link Connection#isValid(int)} —
     * deliberately kept BELOW {@code kekrop-monitor}'s default readiness-check timeout
     * ({@code monitor.check-timeout-seconds}, default 2 s), so a slow database is observed as DOWN by
     * this module's ping rather than making the monitor's outer check look hung. This module never reads
     * any {@code monitor.*} key; the two timeouts are related only by this constant.
     */
    static final int READY_PING_TIMEOUT_SECONDS = 1;

    /**
     * The database {@link #init} opened, held so {@link #shutdown} closes exactly that instance —
     * {@code null} before {@link #init} has run. {@code init}/{@code shutdown} are called sequentially
     * from one thread (see {@code KekropLifecycle}/{@code KekropLifecycleHandle}), but {@link #ready} is
     * called concurrently from a <em>different</em> thread ({@code KekropModule#ready} contract).
     * {@code volatile} for the same cross-thread-visibility reason as {@link #shuttingDown}: without it
     * the polling thread in {@link #ready} has no guarantee of ever seeing {@link #init}'s write, and
     * {@code kekrop-monitor}'s polling thread is typically already running before {@link #init}
     * executes, with no {@code Thread.start} happens-before edge.
     */
    private volatile @Nullable KekropDatabase database;

    /**
     * Set the instant {@link #shutdown()} begins, strictly before the database is closed — {@link
     * #ready()} checks this first, so a caller polling during shutdown never sees a stale "ready"
     * answer ({@code KekropModule#ready()} contract: false again from the moment shutdown begins).
     * {@code volatile} because {@link #ready()} reads it from a different thread than {@link
     * #shutdown()}.
     */
    private volatile boolean shuttingDown = false;

    @Override
    public @NotNull String id() {
        return ID;
    }

    // No after() override: this module declares no ordering constraint of its own (see class
    // Javadoc).

    @Override
    public void init(@NotNull KekropModuleRegistry registry) {
        KekropDatabaseConfig config = resolveConfig(registry, getClass().getClassLoader());
        DataSource dataSource = optionalDataSource(registry);
        database =
                (dataSource != null)
                        ? KekropDatabase.open(dataSource, config)
                        : KekropDatabase.open(config);
    }

    @Override
    public void shutdown() {
        shuttingDown = true;
        KekropDatabase opened = database;
        if (opened != null) {
            opened.close();
        }
    }

    /**
     * Reports readiness by pinging a pooled connection: {@code false} before {@link #init} has opened
     * the database, and again from the moment {@link #shutdown} begins; otherwise borrows a connection
     * via {@link KekropDatabase#withConnection}, runs the standard JDBC {@link Connection#isValid(int)}
     * ping with the fixed {@value #READY_PING_TIMEOUT_SECONDS}-second timeout, and always releases it
     * ({@link KekropDatabase#withConnection} owns the borrow/release lifecycle).
     *
     * <p>Any {@link RuntimeException} — the borrow failing, the ping throwing, or anything else {@link
     * KekropDatabase#withConnection} propagates (wrapped as a {@link
     * org.kekrop.database.KekropDatabaseException}) — is treated as "not ready" and never rethrown
     * ({@code KekropModule#ready} contract).
     *
     * @return {@code true} if a pooled connection answers the ping within the fixed timeout, {@code
     *         false} otherwise
     */
    @Override
    public boolean ready() {
        if (shuttingDown) {
            return false;
        }
        KekropDatabase opened = database;
        if (opened == null) {
            return false;
        }
        try {
            Boolean valid =
                    opened.withConnection(
                            connection -> connection.isValid(READY_PING_TIMEOUT_SECONDS));
            return Boolean.TRUE.equals(valid);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Reads the optional {@link DataSource} entry the application may have put into {@code registry},
     * via {@link KekropModuleRegistry#tryGet tryGet} — {@code null} when it did not, which is a
     * legitimate configuration (the config-only path), not a misconfiguration.
     */
    private static @Nullable DataSource optionalDataSource(@NotNull KekropModuleRegistry registry) {
        return registry.tryGet(DataSource.class).orElse(null);
    }

    /**
     * Resolves this module's {@link KekropDatabaseConfig}: a registry entry wins, the config source is
     * the fallback ({@code DATABASE-CORE-MODULE-3}). Package-private, taking {@code classLoader}
     * explicitly, so the fallback branch is testable against a synthetic classpath resource.
     *
     * <p><b>{@link #init} always uses this overload</b>, never the environment-explicit sibling below,
     * so the fallback resolves the real process environment.
     *
     * @param registry    the registry {@link #init} received, never {@code null}
     * @param classLoader the class loader to resolve the shared config source from when the registry
     *                    carries no entry, never {@code null}
     * @return the resolved config, never {@code null}
     * @throws KekropMissingRegistryEntryException if neither the registry nor the config source can
     *                                              supply one, naming {@link #ID} as the requester
     */
    static @NotNull KekropDatabaseConfig resolveConfig(
            @NotNull KekropModuleRegistry registry, @NotNull ClassLoader classLoader) {
        return resolveConfig(registry, () -> KekropDatabaseConfigLoader.tryLoad(classLoader));
    }

    /**
     * Test seam: like {@link #resolveConfig(KekropModuleRegistry, ClassLoader)}, but
     * resolves the config-source fallback against a caller-supplied {@code environment} map instead of
     * the real process environment, which a test cannot substitute. Never called by production code.
     *
     * @param registry    the registry {@link #init} received, never {@code null}
     * @param classLoader the class loader to resolve the shared config source from when the registry
     *                    carries no entry, never {@code null}
     * @param environment the environment to resolve overrides from instead of the real process
     *                    environment, never {@code null}
     * @return the resolved config, never {@code null}
     * @throws KekropMissingRegistryEntryException if neither the registry nor the config source can
     *                                              supply one, naming {@link #ID} as the requester
     */
    static @NotNull KekropDatabaseConfig resolveConfig(
            @NotNull KekropModuleRegistry registry,
            @NotNull ClassLoader classLoader,
            @NotNull Map<String, String> environment) {
        return resolveConfig(
                registry, () -> KekropDatabaseConfigLoader.tryLoad(classLoader, environment));
    }

    /**
     * Shared precedence logic behind both {@code resolveConfig} overloads above: a registry entry always
     * wins; {@code configSourceLoader} is the fallback; when neither supplies one, {@link
     * KekropModuleRegistry#get} is called anyway — it is certain to throw, since {@code tryGet} found
     * nothing — so the failure keeps the registry's addressed {@link KekropMissingRegistryEntryException}
     * wording.
     */
    private static @NotNull KekropDatabaseConfig resolveConfig(
            @NotNull KekropModuleRegistry registry,
            @NotNull Supplier<Optional<KekropDatabaseConfig>> configSourceLoader) {
        return registry.tryGet(KekropDatabaseConfig.class)
                .or(configSourceLoader)
                .orElseGet(() -> registry.get(KekropDatabaseConfig.class, ID));
    }
}
