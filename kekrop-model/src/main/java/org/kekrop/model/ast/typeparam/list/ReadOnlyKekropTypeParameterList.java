package org.kekrop.model.ast.typeparam.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Represents a read-only list of {@link KekropTypeParameter} elements.
 * This interface provides an immutable view of a collection of type parameters.
 * It extends the {@code ReadOnlyKekropList<KekropTypeParameter>} interface, inheriting
 * its capabilities for accessing the elements without modification.
 * <p>
 * The {@code ReadOnlyKekropTypeParameterList} can be used as a base for creating
 * immutable or restricted-access views of type parameter lists, ensuring that
 * no operations can alter the underlying collection.
 */
public interface ReadOnlyKekropTypeParameterList extends ReadOnlyKekropList<KekropTypeParameter> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropTypeParameterList}.
     *
     * @return an empty read-only type parameter list
     */
    @NotNull
    static ReadOnlyKekropTypeParameterList empty() {
        return KekropTypeParameterList.empty();
    }
}
