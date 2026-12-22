package org.kekrop.model.ast.class_.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only list of {@link KekropComplexType} entries describing the interfaces
 * implemented by a class, enum, or record. Used wherever the set of implemented
 * interfaces must be exposed without allowing mutation.
 */
public interface ReadOnlyKekropClassInterfaceList extends ReadOnlyKekropList<KekropComplexType> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropClassInterfaceList}.
     *
     * @return an empty read-only class interface list
     */
    @NotNull
    static ReadOnlyKekropClassInterfaceList empty() {
        return KekropClassInterfaceList.empty();
    }
}
