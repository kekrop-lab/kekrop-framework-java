package org.kekrop.model.ast.modifier.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only view of a list of {@link KekropModifier} elements with an associated access level.
 */
public interface ReadOnlyKekropModifierList extends ReadOnlyKekropList<KekropModifier> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropModifierList}.
     *
     * @return an empty read-only modifier list
     */
    @NotNull
    static ReadOnlyKekropModifierList empty() {
        return KekropModifierList.empty();
    }

    /**
     * Returns the access level associated with this list.
     *
     * @return the access level
     */
    @NotNull
    AccessLevel getAccessLevel();
}
