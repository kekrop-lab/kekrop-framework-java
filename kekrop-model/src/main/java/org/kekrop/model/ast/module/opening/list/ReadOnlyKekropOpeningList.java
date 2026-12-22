package org.kekrop.model.ast.module.opening.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.module.opening.KekropOpening;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only list of {@link KekropOpening} elements.
 */
public interface ReadOnlyKekropOpeningList extends ReadOnlyKekropList<KekropOpening> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropOpeningList}.
     *
     * @return an empty read-only opening list
     */
    @NotNull
    static ReadOnlyKekropOpeningList empty() {
        return KekropOpeningList.empty();
    }
}
