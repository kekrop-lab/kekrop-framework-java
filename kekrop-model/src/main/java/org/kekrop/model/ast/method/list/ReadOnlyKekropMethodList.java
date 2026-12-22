package org.kekrop.model.ast.method.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only view of a list of {@link KekropMethod} instances.
 *
 * @param <T> the type of method stored in the list
 */
public interface ReadOnlyKekropMethodList<T extends KekropMethod> extends ReadOnlyKekropList<T> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropMethodList}.
     *
     * @param <T> the type of method
     * @return an empty read-only method list
     */
    @NotNull
    static <T extends KekropMethod> ReadOnlyKekropMethodList<T> empty() {
        return KekropMethodList.empty();
    }
}
