package org.kekrop.lifecycle;

import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Test-only access to the package-private {@link KekropRunningModules} constructor, so a
 * {@code kekrop-monitor} test can hand the server an exact, fake module set (an empty one, one with a
 * module id that needs JSON escaping, ...) without running a full {@link KekropLifecycle}. Lives in the
 * {@code org.kekrop.lifecycle} package of this module's test sources only.
 */
public final class RunningModulesForTests {

    private RunningModulesForTests() {}

    public static @NotNull KekropRunningModules of(@NotNull List<KekropModule> modules) {
        return new KekropRunningModules(modules);
    }
}
