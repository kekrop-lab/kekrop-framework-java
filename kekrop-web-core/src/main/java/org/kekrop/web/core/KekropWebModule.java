package org.kekrop.web.core;

import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.web.core.config.KekropWebConfig;
import org.kekrop.web.core.config.KekropWebConfigLoader;
import org.kekrop.web.core.server.KekropWeb;

/**
 * {@code kekrop-web-core}'s own "visiting card" ({@code WEB-CORE-LIFECYCLE-1}):
 * declared as an <b>ordinary</b> {@link KekropModule} participant in the runtime lifecycle SPI —
 * modelled on {@code KekropDatabaseModule} ({@code kekrop-database-core}), with no privileged wiring and
 * no special-casing ahead of anyone else.
 *
 * <p><b>No {@link #after()} override.</b> This module declares no ordering constraint of its own — the
 * whole point ({@code WEB-CORE-LIFECYCLE-5}): {@code kekrop-web-core}
 * must not depend on {@code kekrop-database-core}, or on any other feature module, so it never names one
 * in {@link #after()} either. A consumer's own module that must come up after the web server (rare, but
 * not this module's business to forbid) expresses that itself, via its own {@code after()} naming
 * {@link KekropWebModule}, not the other way around.
 *
 * <p><b>{@link #init}: read config and discover routes, but do NOT open the port.</b> {@link #init}
 * resolves this module's {@link KekropWebConfig} (a registry entry always wins when present; the shared
 * {@code kekrop-lifecycle} config source is the fallback — see {@link #resolveConfig}) and calls
 * {@link KekropWeb#prepare(KekropWebConfig) KekropWeb.prepare(...)}, which
 * discovers every {@code ServiceLoader}-registered route and builds the (not yet listening) Jetty server
 * — deliberately without binding the port.
 *
 * <p><b>{@link #started}: open the port.</b> By the time the loader calls {@link #started()}, every
 * module's {@link #init(KekropModuleRegistry)} has already succeeded, so this server never accepts a
 * request before the rest of the application — including another module's own startup, e.g. a database
 * connection — has come up (the reason {@code KekropModule#started()} exists).
 * This is what lets {@code kekrop-web-core} get that guarantee with no {@link #after()} edge to
 * any other feature — the two modules stay mutually ignorant of each other, exactly as WEB-CORE-STRUCTURE-3 requires.
 *
 * <p><b>{@link #stopping}: stop the server ({@code WEB-CORE-LIFECYCLE-7}).</b> Clears {@link #ready()} first,
 * then stops the {@link KekropWeb} instance {@link #init} built. When it returns, the port is closed and no
 * handler thread is running ({@code Server#stop()} joins its threads), so a handler never touches another
 * module (a database) after that module's {@link #shutdown()} began. In-flight responses are aborted, not
 * awaited. It stops the server whether {@link #started} succeeded, failed or never ran; a failing stop
 * propagates as the {@link KekropWebCoreException} of {@link KekropWeb#stop()}.
 *
 * <p><b>{@link #shutdown}: releases what {@link #stopping} did not ({@code WEB-CORE-LIFECYCLE-8}).</b> Clears
 * {@link #ready()} and stops the prepared server only when {@link #stopping} has not already done so (a
 * rollback after a failed {@code init} never runs {@code stopping()}), so nothing is stopped twice and a
 * repeated {@link #shutdown()} is safe. {@link #stopping()}, {@link #started()} and {@link #shutdown()}
 * before {@link #init} has run are harmless no-ops; {@link KekropWeb#stop()} is likewise harmless on a
 * server that was only prepared, never opened.
 *
 * <p><b>Coexistence with the manual path (scope point).</b> An application that never calls
 * {@link org.kekrop.lifecycle.KekropLifecycle#start} keeps using {@link KekropWeb#start(KekropWebConfig)}
 * directly — nothing here runs unless {@code ServiceLoader} discovers this class, which
 * only happens when the loader is actually invoked. Running <b>both</b> the manual path and the loader
 * under the same configured port is an addressed outcome, not an accidental one: whichever call binds the
 * port second hits the underlying bind collision and fails loudly with a {@link
 * org.kekrop.web.core.KekropWebCoreException} naming the clashing port and the two most likely collision
 * shapes (verified against the actual exception this raises — see {@code KekropWeb#open()}'s own
 * Javadoc — never a bare wrapped {@link java.net.BindException}).
 */
public final class KekropWebModule implements KekropModule {

    /**
     * This module's own identity — used in every startup/shutdown log line the loader prints.
     */
    public static final @NotNull String ID = "kekrop-web";

    /**
     * The server {@link #init} prepared (and {@link #started} may have opened), held so {@link
     * #shutdown} stops exactly that instance — {@code null} before {@link #init} has run. Never read or
     * written concurrently: the loader calls {@code init}, {@code started} and {@code shutdown}
     * sequentially, from one thread, on one module instance (see {@code KekropLifecycle}/{@code
     * KekropLifecycleHandle}).
     */
    private @Nullable KekropWeb web;

    /**
     * Set to {@code true} only once {@link #started} has actually opened the port, and back to
     * {@code false} the instant {@link #stopping} (or {@link #shutdown}) begins — {@link #ready()} is
     * exactly this flag, nothing more. {@code volatile} because, unlike {@code init}/{@code started}/
     * {@code shutdown} themselves, {@link #ready()} is called concurrently, from a different thread, at
     * any point in this module's lifetime ({@code KekropModule#ready()}'s own contract) — the identical
     * cross-thread-visibility reason {@code KekropDatabaseModule#shuttingDown} is {@code volatile}. Left
     * {@code false} when {@link KekropWeb#open()} throws (a failed {@code started()}), since the
     * assignment below only runs after {@code open()} has already returned successfully.
     */
    private volatile boolean ready = false;

    /**
     * How the prepared server is stopped - {@link KekropWeb#stop()} in production; a test seam so a test
     * can observe the module's state at the instant the stop begins.
     */
    private final @NotNull Consumer<KekropWeb> serverStopper;

    /**
     * {@code true} once the prepared server has been stopped successfully, so {@link #shutdown} does not
     * stop it a second time. Left {@code false} when the stop failed, so the shutdown pass retries the
     * release. Same single-thread access as {@link #web}.
     */
    private boolean serverStopped = false;

    /** Creates the module the lifecycle loader instantiates through {@code ServiceLoader}. */
    public KekropWebModule() {
        this(KekropWeb::stop);
    }

    /** Test seam: a module whose server stop is performed by {@code serverStopper}. */
    KekropWebModule(@NotNull Consumer<KekropWeb> serverStopper) {
        this.serverStopper = serverStopper;
    }

    @Override
    public @NotNull String id() {
        return ID;
    }

    // No after() override: this module declares no ordering constraint of its own (see class
    // Javadoc).

    /**
     * Resolves the configuration and prepares the server without opening the port (see the class
     * Javadoc).
     *
     * @param registry the registry the lifecycle built, never {@code null}
     * @throws org.kekrop.lifecycle.KekropLifecycleException if the shared config source cannot be read
     * @throws org.kekrop.web.core.route.DuplicateRouteException as for {@link KekropWeb#prepare(KekropWebConfig)}
     * @throws org.kekrop.web.core.route.DuplicatePathVariableException as for {@link KekropWeb#prepare(KekropWebConfig)}
     * @throws org.kekrop.web.core.route.DuplicateSocketAddressException as for {@link KekropWeb#prepare(KekropWebConfig)}
     */
    @Override
    public void init(@NotNull KekropModuleRegistry registry) {
        KekropWebConfig config = resolveConfig(registry, getClass().getClassLoader());
        web = KekropWeb.prepare(config);
        serverStopped = false;
    }

    /**
     * Opens the port of the server {@link #init} prepared; a no-op when {@code init} has not run.
     * {@link #ready()} becomes {@code true} only once the port is open.
     *
     * @throws KekropWebCoreException if the server fails to start, e.g. the port is already bound
     */
    @Override
    public void started() {
        KekropWeb prepared = web;
        if (prepared != null) {
            prepared.open();
            // Only reached once open() has returned successfully - a thrown KekropWebCoreException
            // leaves ready false, matching the "false after a failed started()" contract.
            ready = true;
        }
    }

    @Override
    public void stopping() {
        // Cleared before the server is stopped, so a concurrent ready() poller never sees a stale
        // "ready"
        // while the stop is under way (WEB-CORE-LIFECYCLE-3, -7).
        ready = false;
        stopServerOnce();
    }

    @Override
    public void shutdown() {
        // Also clears the flag: a rollback after a failed init never runs stopping()
        // (WEB-CORE-LIFECYCLE-8).
        ready = false;
        stopServerOnce();
    }

    /**
     * Stops the prepared server unless an earlier call already did. The flag is set only after a
     * successful stop, so a stop that failed in {@link #stopping()} is retried by {@link #shutdown()}.
     */
    private void stopServerOnce() {
        KekropWeb prepared = web;
        if (prepared != null && !serverStopped) {
            serverStopper.accept(prepared);
            serverStopped = true;
        }
    }

    /**
     * Reports {@code true} only between a successful {@link #started()} (the port is open) and the start
     * of {@link #stopping()} (or of {@link #shutdown()}, when {@code stopping()} did not run) — see {@link #ready} for the flag this method returns as-is. Never
     * throws: unlike {@code KekropDatabaseModule#ready()}, there is no I/O here to fail
     * — reading a {@code volatile boolean} cannot throw.
     *
     * @return {@code true} if the port is currently open, {@code false} otherwise
     */
    @Override
    public boolean ready() {
        return ready;
    }

    /**
     * Test-only accessor (this module's own test suite, {@code KekropWebModuleTest}, same package):
     * the {@link KekropWeb} instance {@link #init} prepared, or {@code null} before {@link #init} has
     * run. Never used by production code — {@link #started()}/{@link #shutdown()} above read the
     * private {@link #web} field directly.
     */
    @Nullable
    KekropWeb preparedWeb() {
        return web;
    }

    /**
     * Resolves this module's {@link KekropWebConfig} — a registry entry always wins when present;
     * {@link KekropWebConfigLoader#load(ClassLoader) the shared config source} (environment &rarr;
     * {@code kekrop.properties} file &rarr; {@code KekropWebConfig}'s own defaults) is the fallback.
     * Unlike {@code KekropDatabaseModule}'s own {@code resolveConfig}, no third, addressed
     * "neither source supplied one" failure exists here: every {@link KekropWebConfig} member documents
     * its own default ({@code WEB-CORE-LIFECYCLE-4}, {@code WEB-CORE-CONFIG-2}), so the config-source fallback always
     * succeeds — there is no field with no sensible default, the way a database URL has none.
     * <p>
     * Package-private, taking {@code classLoader} explicitly, so the config-source fallback branch is
     * exercisable against a synthetic classpath resource in a test, without touching this module's own
     * defining class loader — precedent: {@code KekropDatabaseModule#resolveConfig}.
     * <p>
     * <b>Production code (this class's own {@link #init}) always uses this overload</b> — never the
     * environment-explicit sibling below — so {@link KekropWebConfigLoader#load(ClassLoader)}'s own
     * two-argument {@code KekropConfigSource.load(...)} keeps resolving the real process environment and
     * the startup-resolution log line still fires exactly once, from this one real call.
     *
     * @param registry    the registry {@link #init} received, never {@code null}
     * @param classLoader the class loader to resolve the shared config source from when the registry
     *                    carries no entry, never {@code null}
     * @return the resolved config, never {@code null}
     */
    static @NotNull KekropWebConfig resolveConfig(
            @NotNull KekropModuleRegistry registry, @NotNull ClassLoader classLoader) {
        return resolveConfig(registry, () -> KekropWebConfigLoader.load(classLoader));
    }

    /**
     * Test seam, mirroring {@code KekropDatabaseModule#resolveConfig(KekropModuleRegistry, ClassLoader,
     * Map)}: like {@link #resolveConfig(KekropModuleRegistry, ClassLoader)}, but resolves the
     * config-source fallback against a caller-supplied {@code environment} map instead of the real,
     * process-wide environment — the affordance {@link KekropWebConfigLoader#load(ClassLoader, Map)}
     * exists for, since the real environment cannot be substituted for a test scenario.
     * Never called by production code (see the sibling overload's own Javadoc for why).
     *
     * @param registry    the registry {@link #init} received, never {@code null}
     * @param classLoader the class loader to resolve the shared config source from when the registry
     *                    carries no entry, never {@code null}
     * @param environment the environment to resolve overrides from instead of the real process
     *                    environment, never {@code null}
     * @return the resolved config, never {@code null}
     */
    static @NotNull KekropWebConfig resolveConfig(
            @NotNull KekropModuleRegistry registry,
            @NotNull ClassLoader classLoader,
            @NotNull Map<String, String> environment) {
        return resolveConfig(registry, () -> KekropWebConfigLoader.load(classLoader, environment));
    }

    /**
     * Shared precedence logic behind both {@code resolveConfig} overloads above: a registry entry always
     * wins; {@code configSourceLoader} (either overload's own way of reaching
     * {@link KekropWebConfigLoader}) is the fallback.
     */
    private static @NotNull KekropWebConfig resolveConfig(
            @NotNull KekropModuleRegistry registry,
            @NotNull Supplier<KekropWebConfig> configSourceLoader) {
        Optional<KekropWebConfig> fromRegistry = registry.tryGet(KekropWebConfig.class);
        return fromRegistry.orElseGet(configSourceLoader);
    }
}
