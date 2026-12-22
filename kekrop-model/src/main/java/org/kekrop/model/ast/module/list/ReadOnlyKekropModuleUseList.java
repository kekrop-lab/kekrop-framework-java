package org.kekrop.model.ast.module.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Read-only interface for module usage declarations.
 */
public interface ReadOnlyKekropModuleUseList extends ReadOnlyKekropList<String> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropModuleUseList}.
     *
     * @return an empty read-only module use list
     */
    @NotNull
    static ReadOnlyKekropModuleUseList empty() {
        return KekropModuleUseList.empty();
    }
}
