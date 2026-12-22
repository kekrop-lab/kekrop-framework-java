package org.kekrop.model.ast.class_.enum_.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstant;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only view of a list of enum constants.
 * This interface exposes an immutable view for accessing {@link KekropEnumConstant}
 * entries without modification operations.
 */
public interface ReadOnlyKekropEnumConstantList extends ReadOnlyKekropList<KekropEnumConstant> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropEnumConstantList}.
     *
     * @return an empty read-only enum constant list
     */
    @NotNull
    static ReadOnlyKekropEnumConstantList empty() {
        return KekropEnumConstantList.empty();
    }
}
