package org.kekrop.model.ast.module.provision.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.module.provision.KekropProvision;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only list of {@link KekropProvision} elements.
 */
public interface ReadOnlyKekropProvisionList extends ReadOnlyKekropList<KekropProvision> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropProvisionList}.
     *
     * @return an empty read-only provision list
     */
    @NotNull
    static ReadOnlyKekropProvisionList empty() {
        return KekropProvisionList.empty();
    }
}
