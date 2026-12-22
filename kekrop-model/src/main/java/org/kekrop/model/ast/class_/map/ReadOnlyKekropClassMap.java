package org.kekrop.model.ast.class_.map;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.collection.map.ReadOnlyKekropMap;

/**
 * A read-only view of a map containing {@link KekropClass} instances.
 * Typically, maps class simple names to their corresponding class models.
 */
public interface ReadOnlyKekropClassMap extends ReadOnlyKekropMap<String, KekropClass<?>> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropClassMap}.
     *
     * @return an empty read-only class map
     */
    @NotNull
    static ReadOnlyKekropClassMap empty() {
        return KekropClassMap.empty();
    }
}
