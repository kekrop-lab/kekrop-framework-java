package org.kekrop.model.ast.switch_.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.switch_.SwitchCase;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Represents a read-only view of a list of {@link SwitchCase} elements.
 */
public interface ReadOnlyKekropSwitchCaseList extends ReadOnlyKekropList<SwitchCase> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropSwitchCaseList}.
     *
     * @return an empty read-only switch case list
     */
    @NotNull
    static ReadOnlyKekropSwitchCaseList empty() {
        return KekropSwitchCaseList.empty();
    }
}
