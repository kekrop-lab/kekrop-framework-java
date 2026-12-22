package org.kekrop.model.ast.annotation.parameter.map;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.collection.map.ReadOnlyKekropMap;

/**
 * A read-only view of a map containing annotation parameters.
 * Maps parameter names to their corresponding values.
 */
public interface ReadOnlyKekropAnnotationParameterMap
        extends ReadOnlyKekropMap<String, KekropAnnotationParameter> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropAnnotationParameterMap}.
     *
     * @return an empty read-only annotation parameter map
     */
    @NotNull
    static ReadOnlyKekropAnnotationParameterMap empty() {
        return KekropAnnotationParameterMap.empty();
    }
}
