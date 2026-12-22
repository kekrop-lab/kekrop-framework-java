package org.kekrop.monitor;

import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;
import org.kekrop.lifecycle.KekropRunningModules;
import org.kekrop.monitor.config.KekropMonitorConfig;
import org.kekrop.monitor.config.KekropMonitorConfigLoader;
import org.kekrop.monitor.server.KekropMonitorServer;

/**
 * The runtime-lifecycle participant of the monitor: a <b>run-first</b> {@link KekropModule}
 * (MONITOR-MODULE-1) that opens its service port from {@link #init}, not from {@link #started()}
 * (MONITOR-MODULE-2, MONITOR-MODULE-8), stops it in {@link #shutdown} (MONITOR-MODULE-6,
 * MONITOR-MODULE-10) and, with {@code monitor.enabled=false}, opens no port at all (MONITOR-MODULE-4).
 */
public final class KekropMonitorModule implements KekropModule {

    /**
     * This module's own identity: the value of {@link #id()}, the module id the lifecycle prints in its
     * startup-order and rollback log lines, and the key under which {@link #init} reads its
     * {@link KekropRunningModules} registry entry.
     */
    public static final @NotNull String ID = "kekrop-monitor";

    /**
     * The server {@link #init} opened, or {@code null} when {@code monitor.enabled=false} (or before
     * {@link #init} has run). Never read or written concurrently: the loader calls {@code init} and
     * {@code shutdown} sequentially, from one thread, on one module instance.
     */
    private @Nullable KekropMonitorServer server;

    @NotNull
    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean first() {
        return true;
    }

    /**
     * Opens the service port, unless {@code monitor.enabled=false}, in which case nothing is read from the
     * registry and nothing is opened. Called once, by the lifecycle, before any other module's {@code init}.
     *
     * @param registry the lifecycle's registry, never {@code null}; its {@link KekropMonitorConfig} entry,
     *                 when present, replaces the configuration source (see {@link #resolveConfig})
     * @throws KekropMonitorException if the configuration source holds an unparsable or invalid value, or
     *                                the port cannot be bound
     * @throws org.kekrop.lifecycle.KekropMissingRegistryEntryException if the module is enabled and the
     *                                registry carries no {@link KekropRunningModules} entry
     */
    @Override
    public void init(@NotNull KekropModuleRegistry registry) {
        KekropMonitorConfig config = resolveConfig(registry, getClass().getClassLoader());
        if (!config.enabled()) {
            return;
        }
        KekropRunningModules runningModules = registry.get(KekropRunningModules.class, ID);
        server = KekropMonitorServer.open(config, runningModules);
    }

    /**
     * Stops the server {@link #init} opened. Does nothing when no port was opened (disabled, or {@code init}
     * never ran). Does not reset {@link #boundPort()}.
     */
    @Override
    public void shutdown() {
        KekropMonitorServer opened = server;
        if (opened != null) {
            opened.stop();
        }
    }

    /**
     * The port actually bound by {@link #init}, so that a consumer (or a test run with
     * {@code monitor.port=0}) can read back where an ephemeral port landed (MONITOR-MODULE-3).
     *
     * @return the bound port, or {@link OptionalInt#empty()} if {@code monitor.enabled=false} or
     * {@link #init} has not run yet
     */
    public @NotNull OptionalInt boundPort() {
        KekropMonitorServer opened = server;
        return opened == null ? OptionalInt.empty() : OptionalInt.of(opened.port());
    }

    /**
     * Resolves this module's {@link KekropMonitorConfig}: a registry entry wins when present, otherwise
     * {@link KekropMonitorConfigLoader#load(ClassLoader)} (MONITOR-MODULE-5). Package-private, taking
     * {@code classLoader} explicitly, so the fallback branch is exercisable against a synthetic classpath
     * resource in a test.
     *
     * @param registry    the registry {@link #init} received, never {@code null}
     * @param classLoader the class loader to resolve the shared config source from when the registry
     *                    carries no entry, never {@code null}
     * @return the resolved config, never {@code null}
     */
    static @NotNull KekropMonitorConfig resolveConfig(
            @NotNull KekropModuleRegistry registry, @NotNull ClassLoader classLoader) {
        return resolveConfig(registry, () -> KekropMonitorConfigLoader.load(classLoader));
    }

    /**
     * Test seam: like {@link #resolveConfig(KekropModuleRegistry, ClassLoader)}, but resolves the
     * config-source fallback against a caller-supplied {@code environment} map instead of the real process
     * environment.
     *
     * @param registry    the registry {@link #init} received, never {@code null}
     * @param classLoader the class loader to resolve the shared config source from when the registry
     *                    carries no entry, never {@code null}
     * @param environment the environment to resolve overrides from instead of the real process
     *                    environment, never {@code null}
     * @return the resolved config, never {@code null}
     */
    static @NotNull KekropMonitorConfig resolveConfig(
            @NotNull KekropModuleRegistry registry,
            @NotNull ClassLoader classLoader,
            @NotNull Map<String, String> environment) {
        return resolveConfig(
                registry, () -> KekropMonitorConfigLoader.load(classLoader, environment));
    }

    private static @NotNull KekropMonitorConfig resolveConfig(
            @NotNull KekropModuleRegistry registry,
            @NotNull Supplier<KekropMonitorConfig> configSourceLoader) {
        Objects.requireNonNull(registry, "registry");
        return registry.tryGet(KekropMonitorConfig.class).orElseGet(configSourceLoader);
    }
}
