package org.kekrop.model.ast.statement.return_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.expression.KekropExpression;

/**
 * A builder for {@link ReturnStatement}.
 */
public final class ReturnStatementBuilder {
    /**
     * Constructs a new {@code ReturnStatementBuilder}.
     */
    public ReturnStatementBuilder() {}

    private KekropExpression expression;

    @NotNull
    public ReturnStatementBuilder withExpression(@Nullable KekropExpression expression) {
        this.expression = expression;
        return this;
    }

    @NotNull
    public ReturnStatement build() {
        return new ReturnStatement(expression);
    }
}
