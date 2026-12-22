package org.kekrop.lifecycle;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNull;

/**
 * Discovers {@link KekropModule} implementations through {@link ServiceLoader} from a caller-supplied
 * class loader (LIFECYCLE-DISCOVERY-1).
 * <p>
 * The returned list is "all discovered modules", not "ordered modules": callers MUST NOT depend on its
 * order, {@link KekropModuleChain} derives the startup order (LIFECYCLE-DISCOVERY-4).
 */
public final class KekropModuleLoader {

    /**
     * Never instantiated: discovery is a pure static operation with no state to hold, so even a
     * reflective instantiation fails.
     *
     * @throws AssertionError always
     */
    private KekropModuleLoader() {
        throw new AssertionError("KekropModuleLoader is not instantiable");
    }

    /**
     * Discovers all {@link KekropModule} implementations registered for the given class loader.
     *
     * @param classLoader the class loader to discover modules from, never {@code null}
     * @return every discovered module, in no guaranteed order, never {@code null}; empty when none are
     *         registered
     * @throws KekropLifecycleException if a registered provider cannot be loaded or instantiated (the
     *                                   underlying {@link ServiceConfigurationError} is retained as the
     *                                   cause)
     * @throws NullPointerException     if {@code classLoader} is {@code null}: rejected rather than
     *                                   letting {@code ServiceLoader.load(service, null)} silently fall
     *                                   back to the system class loader, which would discover a different
     *                                   set than the one the caller meant
     */
    @NotNull
    public static List<KekropModule> load(@NotNull ClassLoader classLoader) {
        // Fail-fast: a null loader is a programming error (LIFECYCLE-DISCOVERY-3), rejected loudly
        // instead of
        // discovering the wrong set.
        Objects.requireNonNull(classLoader, "classLoader");
        ServiceLoader<KekropModule> serviceLoader =
                ServiceLoader.load(KekropModule.class, classLoader);
        List<KekropModule> modules = new ArrayList<>();
        try {
            // Iterating is what instantiates each provider, so a ServiceConfigurationError from a
            // broken registration is raised here and wrapped, not lazily deep in downstream code.
            for (KekropModule module : serviceLoader) {
                modules.add(module);
            }
        } catch (ServiceConfigurationError e) {
            throw new KekropLifecycleException("module discovery via ServiceLoader failed", e);
        }
        return modules;
    }
}
