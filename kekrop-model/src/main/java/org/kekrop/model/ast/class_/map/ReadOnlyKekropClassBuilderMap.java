package org.kekrop.model.ast.class_.map;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.collection.map.ReadOnlyKekropMap;

/**
 * A read-only view of a map containing class builders.
 * Maps fully qualified class names to their corresponding {@link KekropClassBuilder} instances.
 */
public interface ReadOnlyKekropClassBuilderMap
        extends ReadOnlyKekropMap<String, KekropClassBuilder<?, ?, ?>> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropClassBuilderMap}.
     *
     * @return an empty read-only class builder map
     */
    @NotNull
    static ReadOnlyKekropClassBuilderMap empty() {
        return KekropClassBuilderMap.empty();
    }
}
