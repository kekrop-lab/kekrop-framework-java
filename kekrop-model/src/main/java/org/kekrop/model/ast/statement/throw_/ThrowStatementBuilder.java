package org.kekrop.model.ast.statement.throw_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;

/**
 * A builder for {@link ThrowStatement}.
 */
public final class ThrowStatementBuilder {
    /**
     * Constructs a new {@code ThrowStatementBuilder}.
     */
    public ThrowStatementBuilder() {}

    private KekropExpression expression;

    @NotNull
    public ThrowStatementBuilder withExpression(@NotNull KekropExpression expression) {
        this.expression = expression;
        return this;
    }

    @NotNull
    public ThrowStatement build() {
        if (expression == null) {
            throw new KekropStructureException("expression must be set");
        }
        return new ThrowStatement(expression);
    }
}
