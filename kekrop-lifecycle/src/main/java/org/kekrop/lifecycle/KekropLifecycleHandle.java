package org.kekrop.lifecycle;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.logger.KekropLogger;

/**
 * The running application's handle on the modules {@link KekropLifecycle#start} initialized, returned
 * once every module has come up successfully (LIFECYCLE-STARTUP-12, LIFECYCLE-STARTUP-13).
 * <p>
 * {@link #shutdown()} runs two passes (LIFECYCLE-STARTUP-22): {@link KekropModule#stopping()} on every module,
 * then {@link KekropModule#shutdown()} on every module. The stop pass tolerates a failing {@code stopping()}
 * (LIFECYCLE-STARTUP-23) so that the resources are still released; the {@code shutdown()} pass is
 * fail-fast, deliberately unlike {@link KekropLifecycle}'s own rollback: a module's {@code shutdown()}
 * throwing propagates at once and leaves the modules still earlier in the startup order un-shut-down.
 */
public final class KekropLifecycleHandle {

    @NotNull private final List<KekropModule> startupOrder;
    private static final KekropLogger LOG = KekropLogger.getLogger(KekropLifecycleHandle.class);

    KekropLifecycleHandle(@NotNull List<KekropModule> startupOrder) {
        this.startupOrder = List.copyOf(startupOrder);
    }

    /**
     * Returns the derived startup order this handle drives {@link #shutdown()} against, in the order
     * the modules were actually initialized.
     *
     * @return an unmodifiable copy of the modules, never {@code null}
     */
    @NotNull
    public List<KekropModule> startupOrder() {
        return startupOrder;
    }

    /**
     * Stops, then shuts down, every module. Pass 1 calls {@link KekropModule#stopping()} on every module
     * in the reverse of the startup order, logging one line per module before it; only once every
     * {@code stopping()} has returned does pass 2 call {@link KekropModule#shutdown()} in the same
     * reverse order, logging one line per module before it.
     * <p>
     * A {@code stopping()} that throws a {@link RuntimeException} is logged as a warning naming the module
     * and pass 1 continues; it is never rethrown. An {@link Error} propagates at once.
     *
     * @throws RuntimeException whatever a module's own {@link KekropModule#shutdown()} throws, as soon
     *                          as it is thrown — see the class javadoc for why this is fail-fast rather
     *                          than aggregating
     */
    public void shutdown() {
        for (int i = startupOrder.size() - 1; i >= 0; i--) {
            KekropModule module = startupOrder.get(i);
            String id = KekropModuleChain.idOf(module);
            LOG.info("Stopping module '" + id + "'.");
            try {
                module.stopping();
            } catch (RuntimeException stoppingFailure) {
                // Not rethrown: the shutdown pass below still has to release the resources.
                LOG.warn("Stopping of module '" + id + "' failed: " + stoppingFailure);
            }
        }
        for (int i = startupOrder.size() - 1; i >= 0; i--) {
            KekropModule module = startupOrder.get(i);
            LOG.info("Shutting down module '" + KekropModuleChain.idOf(module) + "'.");
            module.shutdown();
        }
    }
}
