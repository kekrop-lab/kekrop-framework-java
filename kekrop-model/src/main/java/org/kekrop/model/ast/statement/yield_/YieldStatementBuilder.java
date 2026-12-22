package org.kekrop.model.ast.statement.yield_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;

/**
 * A builder for {@link YieldStatement}.
 */
public final class YieldStatementBuilder {
    /**
     * Constructs a new {@code YieldStatementBuilder}.
     */
    public YieldStatementBuilder() {}

    private KekropExpression expression;

    @NotNull
    public YieldStatementBuilder withExpression(@NotNull KekropExpression expression) {
        this.expression = expression;
        return this;
    }

    @NotNull
    public YieldStatement build() {
        if (expression == null) {
            throw new KekropStructureException("expression must be set");
        }
        return new YieldStatement(expression);
    }
}
