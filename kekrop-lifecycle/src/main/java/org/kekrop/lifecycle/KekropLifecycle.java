package org.kekrop.lifecycle;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.logger.KekropLogger;

/**
 * The entry point of the runtime module lifecycle: discovers every {@link KekropModule} on the class
 * path, derives the startup order, initializes and starts them, and returns the handle for the ordered
 * shutdown (LIFECYCLE-STARTUP-1).
 * <p>
 * A service offered, never a mandatory path: an application that never calls {@link #start} composes its
 * modules by hand (LIFECYCLE-STARTUP-19). A failure aborts the startup and rolls back the modules already
 * initialized; see {@link KekropLifecycleException} for how the original failure and any rollback failure
 * are attached to what is thrown.
 */
public final class KekropLifecycle {

    private static final KekropLogger LOG = KekropLogger.getLogger(KekropLifecycle.class);

    /**
     * Never instantiated: {@code start} is a pure static operation, and the state of a running
     * application is the returned {@link KekropLifecycleHandle}, not this class. Even a reflective
     * instantiation fails.
     *
     * @throws AssertionError always
     */
    private KekropLifecycle() {
        throw new AssertionError("KekropLifecycle is not instantiable");
    }

    /**
     * Discovers, orders and initializes every {@link KekropModule} found on the current thread's context
     * class loader, against an empty {@link KekropModuleRegistry}, logging through {@link KekropLogger}
     * (LIFECYCLE-STARTUP-4).
     *
     * @return a handle for driving the mirrored, ordered shutdown once every module has started, never
     *         {@code null}
     * @throws NullPointerException     if the current thread has no context class loader
     * @throws KekropLifecycleException if discovery, ordering, the effective-settings step, or any
     *                                   module's {@code init} or {@code started()} fails — see
     *                                   {@link KekropLifecycleException} for how each failure is reported
     */
    @NotNull
    public static KekropLifecycleHandle start() {
        return start(
                Thread.currentThread().getContextClassLoader(),
                KekropModuleRegistry.builder().build());
    }

    /**
     * Discovers, orders and initializes every {@link KekropModule} found on {@code classLoader}'s
     * classpath, logging through {@link KekropLogger} (LIFECYCLE-LOGGING-1).
     *
     * @param classLoader the class loader to discover modules from, never {@code null}
     * @param registry    the configuration registry the application filled before this call, never
     *                     {@code null}
     * @return a handle for driving the mirrored, ordered shutdown once every module has started, never
     *         {@code null}
     * @throws NullPointerException     if {@code classLoader} or {@code registry} is {@code null}, naming
     *                                  the argument, before any module is discovered (LIFECYCLE-STARTUP-20)
     * @throws KekropLifecycleException if discovery, ordering, the effective-settings step, or any
     *                                   module's {@code init} or {@code started()} fails — see
     *                                   {@link KekropLifecycleException} for how each failure is reported
     */
    @NotNull
    public static KekropLifecycleHandle start(
            @NotNull ClassLoader classLoader, @NotNull KekropModuleRegistry registry) {
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(registry, "registry");

        List<KekropModule> discovered = KekropModuleLoader.load(classLoader);
        KekropModuleChain chain = KekropModuleChain.of(discovered);

        // The startup log of effective settings: once, after discovery and before the first init().
        KekropConfigStartupLog.log(classLoader);

        return initializeInOrder(chain.modules(), registry);
    }

    /**
     * Initializes every module in {@code order}, in that order, against {@code registry}, then runs
     * {@link KekropModule#started()} over the same order in a second pass, only once every module's
     * {@code init} has succeeded; a failure in either pass rolls back the initialized modules.
     * Package-private so the behavior can be driven against a hand-built order.
     *
     * @param order    the already-validated, already-ordered modules to initialize, never {@code null}
     * @param registry the configuration registry the application filled before this call, never
     *                 {@code null}
     * @return a handle for driving the mirrored, ordered shutdown once every module has started, never
     *         {@code null}
     * @throws KekropLifecycleException if any module's {@code init} or {@code started()} fails, after
     *                                   every already-initialized module has been rolled back
     */
    @NotNull
    static KekropLifecycleHandle initializeInOrder(
            @NotNull List<KekropModule> order, @NotNull KekropModuleRegistry registry) {
        // Always logged: these lines make an unexpected participant visible (LIFECYCLE-STARTUP-5).
        LOG.info("Resolved " + order.size() + " module(s): " + idsOf(order));
        LOG.info("Startup order: " + idsOf(order));

        // A read-only, live view of the running module instances themselves, layered onto the
        // application-built registry (LIFECYCLE-RUNNING-8).
        KekropRunningModules runningModules = new KekropRunningModules(order);
        KekropModuleRegistry registryWithRunningModules =
                registry.withEntry(KekropRunningModules.class, runningModules);

        List<KekropModule> initialized = new ArrayList<>(order.size());
        for (KekropModule module : order) {
            String id = KekropModuleChain.idOf(module);
            try {
                module.init(registryWithRunningModules);
            } catch (RuntimeException initFailure) {
                throw rollback("initialize", module, id, initFailure, initialized, false);
            }
            initialized.add(module);
        }

        // Second pass, same order, only once every module's init() above has succeeded
        // (LIFECYCLE-STARTUP-6).
        for (KekropModule module : order) {
            String id = KekropModuleChain.idOf(module);
            try {
                module.started();
            } catch (RuntimeException startedFailure) {
                throw rollback("start", module, id, startedFailure, initialized, true);
            }
        }

        return new KekropLifecycleHandle(order);
    }

    /**
     * Rolls back every already-initialized module in reverse order after {@code failedModule}'s
     * {@code init} or {@code started()} threw {@code failureCause}, then returns the exception to throw
     * (never throws directly, so the caller's own {@code throw} keeps the stack pointing at {@link #start}).
     * <p>
     * The original failure is the returned exception's {@link Throwable#getCause() cause}; a failure of a
     * module's own {@code shutdown()} during the rollback is attached via
     * {@link Throwable#addSuppressed(Throwable)} and never replaces it (LIFECYCLE-STARTUP-10).
     *
     * @param failedModule the module whose {@code init} or {@code started()} threw
     * @param failedId     {@code failedModule}'s {@link KekropModule#id()}, for the thrown message
     * @param failureCause what {@code failedModule} threw, kept as the returned exception's cause
     * @param initialized  the modules whose {@code init} has already succeeded, in startup order
     * @param stopFirst whether {@code stopping()} runs over the rollback set before the {@code shutdown()}
     *                  pass — {@code true} only after a failed {@code started()}
     * @param phaseVerb names, in the thrown message, which pass failed — {@code "initialize"} or
     *                  {@code "start"}
     */
    @NotNull
    private static KekropLifecycleException rollback(
            @NotNull String phaseVerb,
            @NotNull KekropModule failedModule,
            @NotNull String failedId,
            @NotNull RuntimeException failureCause,
            @NotNull List<KekropModule> initialized,
            boolean stopFirst) {
        String rollbackDescription =
                initialized.isEmpty()
                        ? "no other module had started yet"
                        : "rolling back "
                                + initialized.size()
                                + " already-initialized module(s) in reverse order";
        KekropLifecycleException failure =
                new KekropLifecycleException(
                        "Module '"
                                + failedId
                                + "' ("
                                + failedModule.getClass().getName()
                                + ") failed to "
                                + phaseVerb
                                + "; "
                                + rollbackDescription
                                + ".",
                        failureCause);
        LOG.warn(failure.getMessage());

        // Only a failed started() has had a started() run on anything, so only it gets a stop pass
        // (LIFECYCLE-STARTUP-24, LIFECYCLE-STARTUP-25); a failed init rolls back with shutdown()
        // alone.
        if (stopFirst) {
            for (int i = initialized.size() - 1; i >= 0; i--) {
                KekropModule module = initialized.get(i);
                try {
                    module.stopping();
                } catch (RuntimeException stoppingFailure) {
                    String id = KekropModuleChain.idOf(module);
                    LOG.warn("Rollback stopping of module '" + id + "' failed: " + stoppingFailure);
                    failure.addSuppressed(stoppingFailure);
                }
            }
        }

        for (int i = initialized.size() - 1; i >= 0; i--) {
            KekropModule module = initialized.get(i);
            String id = KekropModuleChain.idOf(module);
            try {
                module.shutdown();
                LOG.info("Rolled back module '" + id + "'.");
            } catch (RuntimeException rollbackFailure) {
                // Never mask the original failure: attach as suppressed and keep rolling back the
                // rest.
                LOG.warn("Rollback of module '" + id + "' failed: " + rollbackFailure);
                failure.addSuppressed(rollbackFailure);
            }
        }
        return failure;
    }

    @NotNull
    private static List<String> idsOf(@NotNull List<KekropModule> modules) {
        List<String> ids = new ArrayList<>(modules.size());
        for (KekropModule module : modules) {
            ids.add(KekropModuleChain.idOf(module));
        }
        return ids;
    }
}
