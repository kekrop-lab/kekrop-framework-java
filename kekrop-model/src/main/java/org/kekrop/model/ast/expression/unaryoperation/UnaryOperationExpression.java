package org.kekrop.model.ast.expression.unaryoperation;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.operator.UnaryOperator;

/**
 * Represents a unary operation (e.g., {@code !condition}, {@code ++i}, {@code -value}).
 */
public final class UnaryOperationExpression implements KekropExpression {
    @NotNull private final KekropExpression expression;
    @NotNull private final UnaryOperator operator;
    private final boolean isPrefix;

    UnaryOperationExpression(
            @NotNull KekropExpression expression,
            @NotNull UnaryOperator operator,
            boolean isPrefix) {
        this.expression = expression;
        this.operator = operator;
        this.isPrefix = isPrefix;
    }

    @NotNull
    public KekropExpression getExpression() {
        return expression;
    }

    @NotNull
    public UnaryOperator getOperator() {
        return operator;
    }

    public boolean isPrefix() {
        return isPrefix;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        UnaryOperationExpression that = (UnaryOperationExpression) o;
        return isPrefix == that.isPrefix
                && Objects.equals(expression, that.expression)
                && operator == that.operator;
    }

    @Override
    public int hashCode() {
        return Objects.hash(expression, operator, isPrefix);
    }
}
