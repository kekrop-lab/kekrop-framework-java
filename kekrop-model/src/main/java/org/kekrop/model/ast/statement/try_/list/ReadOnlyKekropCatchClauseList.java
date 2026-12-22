package org.kekrop.model.ast.statement.try_.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.statement.try_.CatchClause;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Represents a read-only view of a list of {@link CatchClause} elements.
 */
public interface ReadOnlyKekropCatchClauseList extends ReadOnlyKekropList<CatchClause> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropCatchClauseList}.
     *
     * @return an empty read-only catch clause list
     */
    @NotNull
    static ReadOnlyKekropCatchClauseList empty() {
        return KekropCatchClauseList.empty();
    }
}
