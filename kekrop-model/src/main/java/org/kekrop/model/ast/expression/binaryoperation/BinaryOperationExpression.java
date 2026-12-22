package org.kekrop.model.ast.expression.binaryoperation;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.operator.BinaryOperator;

/**
 * An expression representing a binary operation (addition, subtraction, etc.).
 */
public final class BinaryOperationExpression implements KekropExpression {
    @NotNull private final KekropExpression left;
    @NotNull private final BinaryOperator operator;
    @NotNull private final KekropExpression right;

    BinaryOperationExpression(
            @NotNull KekropExpression left,
            @NotNull BinaryOperator operator,
            @NotNull KekropExpression right) {
        this.left = left;
        this.operator = operator;
        this.right = right;
    }

    @NotNull
    public KekropExpression getLeft() {
        return left;
    }

    @NotNull
    public BinaryOperator getOperator() {
        return operator;
    }

    @NotNull
    public KekropExpression getRight() {
        return right;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        BinaryOperationExpression that = (BinaryOperationExpression) o;
        return Objects.equals(left, that.left)
                && operator == that.operator
                && Objects.equals(right, that.right);
    }

    @Override
    public int hashCode() {
        return Objects.hash(left, operator, right);
    }
}
