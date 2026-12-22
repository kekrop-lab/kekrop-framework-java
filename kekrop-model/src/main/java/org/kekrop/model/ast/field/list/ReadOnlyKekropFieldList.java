package org.kekrop.model.ast.field.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.field.KekropVariable;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only list of {@link KekropVariable} elements.
 *
 * @param <T> the type of variable contained in this list
 */
public interface ReadOnlyKekropFieldList<T extends KekropVariable> extends ReadOnlyKekropList<T> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropFieldList}.
     *
     * @param <T> the type of variable
     * @return an empty read-only field list
     */
    @NotNull
    static <T extends KekropVariable> ReadOnlyKekropFieldList<T> empty() {
        return KekropFieldList.empty();
    }
}
