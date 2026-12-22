package org.kekrop.model.ast.throwable.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Represents a read-only list of {@link KekropThrowable} elements.
 * This interface provides an immutable view of a collection of thrown exceptions.
 * It extends the {@code ReadOnlyKekropList<KekropThrowable>} interface, inheriting
 * its capabilities for accessing the elements without modification.
 */
public interface ReadOnlyKekropThrowableList extends ReadOnlyKekropList<KekropThrowable> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropThrowableList}.
     *
     * @return an empty read-only throwable list
     */
    @NotNull
    static ReadOnlyKekropThrowableList empty() {
        return KekropThrowableList.empty();
    }
}
