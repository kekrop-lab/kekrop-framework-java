package org.kekrop.lifecycle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * A read-only, live view of every module the lifecycle holds: what a module reads to ask "who else is
 * running, and are they ready?" (LIFECYCLE-RUNNING-1).
 * <p>
 * Reached as {@code registry.get(KekropRunningModules.class, id())}. The list is the derived startup order
 * of the running instances themselves, whether or not their {@code init()}/{@code started()} has completed
 * (LIFECYCLE-RUNNING-7), and an {@link Entry} exposes identity and live readiness only
 * (LIFECYCLE-RUNNING-5).
 */
public final class KekropRunningModules {

    @NotNull private final List<Entry> entries;

    KekropRunningModules(@NotNull List<KekropModule> modules) {
        List<Entry> built = new ArrayList<>(modules.size());
        for (KekropModule module : modules) {
            built.add(new Entry(module));
        }
        this.entries = Collections.unmodifiableList(built);
    }

    /**
     * Returns one read-only, live entry per module the lifecycle holds, in the derived startup order.
     * {@link Entry#ready()} reads the module live (LIFECYCLE-RUNNING-3).
     *
     * @return an unmodifiable, ordered list of entries, never {@code null}
     */
    @NotNull
    public List<Entry> entries() {
        return entries;
    }

    /**
     * One module's read-only identity and live readiness — nothing else is exposed, so nothing reachable
     * from here can call {@code init}/{@code started}/{@code shutdown} on the module it wraps.
     */
    public static final class Entry {

        @NotNull private final KekropModule module;

        private Entry(@NotNull KekropModule module) {
            this.module = module;
        }

        /**
         * Returns the wrapped module's identity, the one its log lines and failure messages use.
         *
         * @return the wrapped module's own {@link KekropModule#id()}, never {@code null}
         */
        @NotNull
        public String id() {
            return KekropModuleChain.idOf(module);
        }

        /**
         * Calls through to the wrapped module on every call, never a snapshot; whatever the module's own
         * {@link KekropModule#ready()} throws propagates unchanged.
         *
         * @return the wrapped module's own {@link KekropModule#ready()}, read live
         */
        public boolean ready() {
            return module.ready();
        }
    }
}
