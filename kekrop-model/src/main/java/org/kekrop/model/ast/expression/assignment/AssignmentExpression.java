package org.kekrop.model.ast.expression.assignment;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;

/**
 * Represents an assignment expression (e.g., {@code a = b} or {@code a += b}).
 */
public final class AssignmentExpression implements KekropExpression {
    @NotNull private final KekropExpression leftHandSide;
    @NotNull private final AssignmentOperator operator;
    @NotNull private final KekropExpression expression;

    AssignmentExpression(
            @NotNull KekropExpression leftHandSide,
            @NotNull AssignmentOperator operator,
            @NotNull KekropExpression expression) {
        this.leftHandSide = leftHandSide;
        this.operator = operator;
        this.expression = expression;
    }

    @NotNull
    public KekropExpression getLeftHandSide() {
        return leftHandSide;
    }

    @NotNull
    public AssignmentOperator getOperator() {
        return operator;
    }

    @NotNull
    public KekropExpression getExpression() {
        return expression;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        AssignmentExpression that = (AssignmentExpression) o;
        return Objects.equals(leftHandSide, that.leftHandSide)
                && operator == that.operator
                && Objects.equals(expression, that.expression);
    }

    @Override
    public int hashCode() {
        return Objects.hash(leftHandSide, operator, expression);
    }
}
