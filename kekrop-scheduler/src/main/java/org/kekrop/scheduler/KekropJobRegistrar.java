package org.kekrop.scheduler;

import org.jetbrains.annotations.NotNull;

/**
 * Contributes job descriptors to the scheduler (SCHEDULER-REGISTRAR-1).
 *
 * <p>Implementations are discovered through {@link java.util.ServiceLoader} over the context class loader,
 * like the web route registrars, so a class needs a public no-argument constructor and a line in
 * {@code META-INF/services/org.kekrop.scheduler.KekropJobRegistrar}. All providers contribute to one
 * builder passed as an argument: there is no static registry (SCHEDULER-REGISTRAR-3). A generated
 * registrar and a hand-written one are treated alike, and both are validated at startup.
 */
public interface KekropJobRegistrar {

    /**
     * Adds this registrar's jobs to {@code jobs}. Called once per registrar, during the scheduler module's
     * {@code init}; the jobs start later, in {@code started()}. An unchecked exception thrown here, like a
     * provider that {@link java.util.ServiceLoader} cannot load, fails startup with a
     * {@code KekropLifecycleException} that names the cause (SCHEDULER-REGISTRAR-1).
     *
     * @param jobs the builder shared by every registrar of this startup, never {@code null}
     */
    void register(@NotNull KekropJobBuilder jobs);
}
