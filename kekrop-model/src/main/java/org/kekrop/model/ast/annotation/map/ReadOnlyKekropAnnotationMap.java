package org.kekrop.model.ast.annotation.map;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.collection.map.ReadOnlyKekropMap;

/**
 * A read-only view of a map containing annotations.
 * Maps annotation types to their corresponding annotation instances.
 */
public interface ReadOnlyKekropAnnotationMap
        extends ReadOnlyKekropMap<KekropComplexType, KekropAnnotation> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropAnnotationMap}.
     *
     * @return an empty read-only annotation map
     */
    @NotNull
    static ReadOnlyKekropAnnotationMap empty() {
        return KekropAnnotationMap.empty();
    }
}
