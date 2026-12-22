package org.kekrop.model.ast.expression.assignment;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.arrayaccess.ArrayAccessExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpression;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpression;

/**
 * A builder for {@link AssignmentExpression}.
 */
public final class AssignmentExpressionBuilder {
    /**
     * Constructs a new {@code AssignmentExpressionBuilder}.
     */
    public AssignmentExpressionBuilder() {}

    private KekropExpression leftHandSide;
    private AssignmentOperator operator = AssignmentOperator.ASSIGN;
    private KekropExpression expression;

    @NotNull
    public AssignmentExpressionBuilder withLeftHandSide(@NotNull KekropExpression leftHandSide) {
        this.leftHandSide = leftHandSide;
        return this;
    }

    @NotNull
    public AssignmentExpressionBuilder withOperator(@NotNull AssignmentOperator operator) {
        this.operator = operator;
        return this;
    }

    @NotNull
    public AssignmentExpressionBuilder withExpression(@NotNull KekropExpression expression) {
        this.expression = expression;
        return this;
    }

    /**
     * Builds the {@link AssignmentExpression}.
     *
     * @return the built assignment expression
     * @throws KekropStructureException if the builder is in an invalid state
     */
    @NotNull
    public AssignmentExpression build() throws KekropStructureException {
        validate();
        return new AssignmentExpression(leftHandSide, operator, expression);
    }

    private void validate() throws KekropStructureException {
        if (leftHandSide == null) {
            throw new KekropStructureException("leftHandSide must be set");
        }
        if (!(leftHandSide instanceof LocalVariableReferenceExpression
                || leftHandSide instanceof FieldAccessorExpression
                || leftHandSide instanceof ArrayAccessExpression)) {
            throw new KekropStructureException(
                    "leftHandSide must be a variable (LocalVariableReferenceExpression, FieldAccessorExpression, or ArrayAccessExpression)");
        }
        if (expression == null) {
            throw new KekropStructureException("expression must be set");
        }
    }
}
