package org.kekrop.model.ast.field.recordcomponent.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only list of {@link KekropRecordComponent} elements.
 */
public interface ReadOnlyKekropRecordComponentList
        extends ReadOnlyKekropList<KekropRecordComponent> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropRecordComponentList}.
     *
     * @return an empty read-only record component list
     */
    @NotNull
    static ReadOnlyKekropRecordComponentList empty() {
        return KekropRecordComponentList.empty();
    }
}
