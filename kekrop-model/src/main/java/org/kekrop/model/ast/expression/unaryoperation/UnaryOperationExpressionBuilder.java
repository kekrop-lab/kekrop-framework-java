package org.kekrop.model.ast.expression.unaryoperation;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.operator.UnaryOperator;

/**
 * A builder for {@link UnaryOperationExpression}.
 */
public final class UnaryOperationExpressionBuilder {
    /**
     * Constructs a new {@code UnaryOperationExpressionBuilder}.
     */
    public UnaryOperationExpressionBuilder() {}

    private KekropExpression expression;
    private UnaryOperator operator;
    private boolean isPrefix = true;

    @NotNull
    public UnaryOperationExpressionBuilder withExpression(@NotNull KekropExpression expression) {
        this.expression = expression;
        return this;
    }

    @NotNull
    public UnaryOperationExpressionBuilder withOperator(@NotNull UnaryOperator operator) {
        this.operator = operator;
        return this;
    }

    @NotNull
    public UnaryOperationExpressionBuilder withPrefix(boolean prefix) {
        isPrefix = prefix;
        return this;
    }

    @NotNull
    public UnaryOperationExpression build() {
        if (expression == null || operator == null) {
            throw new KekropStructureException("expression and operator must be set");
        }
        return new UnaryOperationExpression(expression, operator, isPrefix);
    }
}
