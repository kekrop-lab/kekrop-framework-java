package org.kekrop.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNull;

/**
 * Discovers {@link Handler} implementations through {@link ServiceLoader} from a caller-supplied
 * class loader.
 * <p>
 * The class loader is always an <b>explicit argument</b>, never the ambient context loader
 * (ENGINE-DISCOVERY-4): keeping it in the signature makes the "handlers from the plugin's deps, not user
 * code" invariant visible at every call site.
 * <p>
 * The returned list is "all discovered handlers", not "ordered handlers": {@code ServiceLoader} order
 * is never relied upon (architecture invariant). Ordering — and rejecting a duplicate
 * {@link Handler#handles()} — is {@code HandlerChain}'s job; callers MUST NOT depend on the
 * order of this list. This is a non-instantiable utility class.
 */
public final class HandlerLoader {

    private HandlerLoader() {
        // Utility class: discovery is a pure static operation with no state to hold.
        throw new AssertionError("HandlerLoader is not instantiable");
    }

    /**
     * Discovers all {@link Handler} implementations registered for the given class loader.
     * <p>
     * Discovery is materialized <b>eagerly</b> into a list: {@code ServiceLoader} instantiates
     * providers lazily during iteration, so a broken registration would otherwise surface much later,
     * far from this call. Iterating here forces every provider to be constructed now, turning a
     * discovery failure into an immediate, well-located {@link EngineException}.
     *
     * @param classLoader the class loader to discover handlers from, never {@code null}
     * @return every discovered handler, in no guaranteed order, never {@code null}; empty when none
     *         are registered
     * @throws EngineException if a registered provider cannot be loaded or instantiated (the
     *                         underlying {@link ServiceConfigurationError} is retained as the cause)
     * @throws NullPointerException if {@code classLoader} is {@code null}; {@code ServiceLoader} would
     *                              silently fall back to the system class loader (ENGINE-DISCOVERY-3)
     */
    @NotNull
    public static List<Handler> load(@NotNull ClassLoader classLoader) {
        // Fail-fast: ServiceLoader.load(service, null) silently falls back to the system class
        // loader,
        // which would defeat the whole "handlers only from the explicit (plugin) loader" invariant.
        // A
        // null loader is a programming error, so reject it loudly instead of discovering the wrong
        // set.
        Objects.requireNonNull(classLoader, "classLoader");
        ServiceLoader<Handler> serviceLoader = ServiceLoader.load(Handler.class, classLoader);
        List<Handler> handlers = new ArrayList<>();
        try {
            // Iterating is what instantiates each provider, so a ServiceConfigurationError from a
            // broken registration is raised here and wrapped, not lazily deep in downstream code.
            for (Handler handler : serviceLoader) {
                handlers.add(handler);
            }
        } catch (ServiceConfigurationError e) {
            throw new EngineException("handler discovery via ServiceLoader failed", e);
        }
        return handlers;
    }
}
