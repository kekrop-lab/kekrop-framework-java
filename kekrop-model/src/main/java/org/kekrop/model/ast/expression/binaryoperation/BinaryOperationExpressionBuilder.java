package org.kekrop.model.ast.expression.binaryoperation;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.operator.BinaryOperator;

/**
 * A builder for {@link BinaryOperationExpression}.
 */
public final class BinaryOperationExpressionBuilder {
    /**
     * Constructs a new {@code BinaryOperationExpressionBuilder}.
     */
    public BinaryOperationExpressionBuilder() {}

    private KekropExpression left;
    private BinaryOperator operator;
    private KekropExpression right;

    @NotNull
    public BinaryOperationExpressionBuilder withLeft(@NotNull KekropExpression left) {
        this.left = left;
        return this;
    }

    @NotNull
    public BinaryOperationExpressionBuilder withOperator(@NotNull BinaryOperator operator) {
        this.operator = operator;
        return this;
    }

    @NotNull
    public BinaryOperationExpressionBuilder withRight(@NotNull KekropExpression right) {
        this.right = right;
        return this;
    }

    /**
     * Builds and returns a {@link BinaryOperationExpression} instance.
     *
     * @return the constructed binary operation expression
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public BinaryOperationExpression build() throws KekropStructureException {
        validate();
        return new BinaryOperationExpression(left, operator, right);
    }

    private void validate() throws KekropStructureException {
        if (left == null || operator == null || right == null) {
            throw new KekropStructureException("left, operator and right must be set");
        }
    }
}
