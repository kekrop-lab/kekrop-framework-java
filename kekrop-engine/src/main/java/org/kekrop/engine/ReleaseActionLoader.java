package org.kekrop.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNull;

/**
 * Discovers {@link ReleaseAction} implementations through {@link ServiceLoader} from a caller-supplied
 * class loader — the {@link ReleaseAction} sibling of {@link HandlerLoader}, mirroring it point for point:
 * <ul>
 *   <li>the class loader is an explicit argument, never the ambient context loader, so a release action is
 *       found in <i>the plugin's own dependencies</i> and never on the user project's classpath;</li>
 *   <li>discovery is eager: a broken registration fails immediately, at discovery time, not lazily deep in a
 *       later call;</li>
 *   <li>the result is unordered, so callers must not rely on {@code ServiceLoader}'s own order (a release
 *       action has no {@code after()} to order by, unlike {@link Handler}); every contributed action simply
 *       runs.</li>
 * </ul>
 * This is a non-instantiable utility class.
 */
public final class ReleaseActionLoader {

    private ReleaseActionLoader() {
        // Utility class: discovery is a pure static operation with no state to hold.
        throw new AssertionError("ReleaseActionLoader is not instantiable");
    }

    /**
     * Discovers all {@link ReleaseAction} implementations registered for the given class loader.
     *
     * @param classLoader the class loader to discover release actions from, never {@code null}
     * @return every discovered action, in no guaranteed order, never {@code null}; empty when none are
     * registered — the caller's own goal then writes nothing (the release-action contract)
     * @throws EngineException if a registered provider cannot be loaded or instantiated (the underlying
     *                         {@link ServiceConfigurationError} is retained as the cause)
     * @throws NullPointerException if {@code classLoader} is {@code null}
     */
    @NotNull
    public static List<ReleaseAction> load(@NotNull ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        ServiceLoader<ReleaseAction> serviceLoader =
                ServiceLoader.load(ReleaseAction.class, classLoader);
        List<ReleaseAction> actions = new ArrayList<>();
        try {
            for (ReleaseAction action : serviceLoader) {
                actions.add(action);
            }
        } catch (ServiceConfigurationError e) {
            throw new EngineException("release-action discovery via ServiceLoader failed", e);
        }
        return actions;
    }
}
