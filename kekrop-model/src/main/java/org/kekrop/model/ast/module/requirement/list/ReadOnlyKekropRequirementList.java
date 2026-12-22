package org.kekrop.model.ast.module.requirement.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.module.requirement.KekropRequirement;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only list of {@link KekropRequirement} elements.
 */
public interface ReadOnlyKekropRequirementList extends ReadOnlyKekropList<KekropRequirement> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropRequirementList}.
     *
     * @return an empty read-only requirement list
     */
    @NotNull
    static ReadOnlyKekropRequirementList empty() {
        return KekropRequirementList.empty();
    }
}
