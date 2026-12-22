package org.kekrop.lifecycle;

import java.util.Collections;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * The contract an application module implements to participate in framework-driven startup and
 * shutdown (LIFECYCLE-MODULE-1).
 * <p>
 * A module declares its {@link #id() identity}, the modules it must come up {@link #after()}, how to
 * {@link #init(KekropModuleRegistry) initialize}, what to do once every module has
 * {@link #started() started}, how to {@link #stopping() stop its work}, and how to
 * {@link #shutdown() shut down}. Discovery, ordering and driving these methods are done by
 * {@link KekropModuleLoader}, {@link KekropModuleChain} and {@link KekropLifecycle}, not by this
 * interface.
 */
public interface KekropModule {

    /**
     * Returns this module's own identity, used to address it in log lines and failure messages. Uniqueness
     * is neither required nor checked (LIFECYCLE-ORDERING-2).
     *
     * @return this module's identity, never {@code null}; a module that returns {@code null} is refused with
     *         a {@link KekropLifecycleException} naming its concrete class (LIFECYCLE-ORDERING-15)
     */
    @NotNull
    String id();

    /**
     * Returns the modules this one must be initialized after, named by class (LIFECYCLE-MODULE-5).
     * <p>
     * Relative ordering only, not a presence requirement: a named class that no discovered module owns
     * is dropped with a warning (LIFECYCLE-ORDERING-5). The default is an empty set: no constraint.
     *
     * @return the modules this one comes up after, never {@code null}; empty when there is none
     */
    @NotNull
    default Set<Class<? extends KekropModule>> after() {
        return Collections.emptySet();
    }

    /**
     * Initializes this module.
     * <p>
     * Reads what it needs from the registry the application filled and performs the module's startup work
     * (opening a connection, validating a secret). A failure aborts the whole startup and rolls back the
     * modules already initialized (LIFECYCLE-STARTUP-7, LIFECYCLE-STARTUP-8).
     *
     * @param registry the read-only configuration registry the application filled, never {@code null}
     */
    void init(@NotNull KekropModuleRegistry registry);

    /**
     * Runs once every module's {@link #init(KekropModuleRegistry)} has succeeded, in a second pass over
     * the same order (LIFECYCLE-STARTUP-6): the place for work that must wait until every module is up,
     * without naming another module in {@link #after()}.
     * <p>
     * Defaults to a no-op. A failure here is handled like a failed {@link #init(KekropModuleRegistry)}
     * (LIFECYCLE-STARTUP-9).
     */
    default void started() {
        // Default: nothing to do once every module is up. A module with no such window to close
        // overrides nothing.
    }

    /**
     * Stops this module's work (LIFECYCLE-MODULE-9): stops accepting work, ends background threads and
     * stops scheduled runs. Resources (pools, connections, ports) are released in {@link #shutdown()}.
     * <p>
     * Driven by the lifecycle in the reverse of the startup order, on every module before any module's
     * {@link #shutdown()} (LIFECYCLE-STARTUP-22). Must be safe to call when {@link #started()} never ran
     * or failed. A {@link RuntimeException} is logged and the stop pass continues (LIFECYCLE-STARTUP-23).
     * <p>
     * Defaults to a no-op that throws nothing.
     */
    default void stopping() {
        // Default: no work to stop. A module that does no background work overrides nothing.
    }

    /**
     * Releases whatever this module acquired during {@link #init(KekropModuleRegistry)}. Driven by the
     * lifecycle in the reverse of the startup order.
     * <p>
     * Defaults to a no-op.
     */
    default void shutdown() {
        // Default: nothing to release. A module with no resources to close overrides nothing.
    }

    /**
     * Reports whether this module can currently serve real traffic (LIFECYCLE-MODULE-6).
     * <p>
     * Called concurrently, from another thread, at any time between {@link #init(KekropModuleRegistry)}
     * and after {@link #shutdown()} returns. Implementations must be cheap and thread-safe, and must
     * never throw for an ordinary "not ready" condition: a caller treats a thrown exception as "not
     * ready". Report {@code false} before this module is serving and again from the moment
     * {@link #stopping()} begins.
     * <p>
     * Defaults to {@code true}.
     *
     * @return {@code true} if this module can currently serve real traffic, {@code false} otherwise
     */
    default boolean ready() {
        return true;
    }

    /**
     * Declares that this module initializes before every other module and shuts down after every other
     * module, for a module whose own effect must be visible from the very start of startup (LIFECYCLE-MODULE-7).
     * <p>
     * A run-first module's own {@link #after()} must never name a non-run-first module: the chain fails
     * like an ordinary cycle, naming both modules. The reverse declaration is redundant, never an error.
     * Run-first modules still order among themselves by their own {@link #after()} edges.
     * <p>
     * Defaults to {@code false}.
     *
     * @return {@code true} if this module must initialize before, and shut down after, every other
     *         module; {@code false} for an ordinary module
     */
    default boolean first() {
        return false;
    }
}
