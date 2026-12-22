package org.kekrop.model.ast.class_.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only view of a permitted subclass list.
 */
public interface ReadOnlyKekropPermittedSubclassList extends ReadOnlyKekropList<KekropComplexType> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropPermittedSubclassList}.
     *
     * @return an empty read-only permitted subclass list
     */
    @NotNull
    static ReadOnlyKekropPermittedSubclassList empty() {
        return KekropPermittedSubclassList.empty();
    }
}
