package org.kekrop.model.ast.typearg.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Represents a read-only list of {@link KekropTypeArgument} elements.
 */
public interface ReadOnlyKekropTypeArgumentList extends ReadOnlyKekropList<KekropTypeArgument> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropTypeArgumentList}.
     *
     * @return an empty read-only type argument list
     */
    @NotNull
    static ReadOnlyKekropTypeArgumentList empty() {
        return KekropTypeArgumentList.empty();
    }
}
