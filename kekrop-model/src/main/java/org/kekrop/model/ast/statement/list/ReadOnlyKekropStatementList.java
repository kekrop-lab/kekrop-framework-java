package org.kekrop.model.ast.statement.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Represents a read-only view of a list of {@link KekropStatement} elements.
 * This interface extends {@link ReadOnlyKekropList} and provides an immutable
 * contract for working with collections of {@link KekropStatement}.
 * <p>
 * Implementations of this interface must ensure that the list cannot be modified,
 * providing methods for element retrieval, size checking, containment verification,
 * and conversion to standard collection representations.
 * <p>
 * Use this interface in contexts where only read access to a list of
 * {@link KekropStatement} is required, helping to maintain immutability
 * and avoiding accidental modifications to the underlying data.
 *
 * @see ReadOnlyKekropList
 * @see KekropStatement
 */
public interface ReadOnlyKekropStatementList extends ReadOnlyKekropList<KekropStatement> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropStatementList}.
     *
     * @return an empty read-only statement list
     */
    @NotNull
    static ReadOnlyKekropStatementList empty() {
        return KekropStatementList.empty();
    }
}
