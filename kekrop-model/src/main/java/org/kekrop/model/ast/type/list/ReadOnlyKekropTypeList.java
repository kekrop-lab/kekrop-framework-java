package org.kekrop.model.ast.type.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only view of a list of {@link KekropType} elements.
 *
 * @param <T> the specific type of elements in the list
 */
public interface ReadOnlyKekropTypeList<T extends KekropType> extends ReadOnlyKekropList<T> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropTypeList}.
     *
     * @param <T> the type of type
     * @return an empty read-only type list
     */
    @NotNull
    static <T extends KekropType> ReadOnlyKekropTypeList<T> empty() {
        return KekropTypeList.empty();
    }
}
