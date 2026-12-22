package org.kekrop.model.ast.expression.list;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * A read-only view of a list of {@link KekropExpression} elements.
 */
public interface ReadOnlyKekropExpressionList extends ReadOnlyKekropList<KekropExpression> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropExpressionList}.
     *
     * @return an empty read-only expression list
     */
    @NotNull
    static ReadOnlyKekropExpressionList empty() {
        return KekropExpressionList.empty();
    }
}
