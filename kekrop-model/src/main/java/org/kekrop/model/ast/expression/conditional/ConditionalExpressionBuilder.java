package org.kekrop.model.ast.expression.conditional;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;

/**
 * A builder for {@link ConditionalExpression}.
 */
public final class ConditionalExpressionBuilder {
    /**
     * Constructs a new {@code ConditionalExpressionBuilder}.
     */
    public ConditionalExpressionBuilder() {}

    private KekropExpression condition;
    private KekropExpression trueExpression;
    private KekropExpression falseExpression;

    @NotNull
    public ConditionalExpressionBuilder withCondition(@NotNull KekropExpression condition) {
        this.condition = condition;
        return this;
    }

    @NotNull
    public ConditionalExpressionBuilder withTrueExpression(
            @NotNull KekropExpression trueExpression) {
        this.trueExpression = trueExpression;
        return this;
    }

    @NotNull
    public ConditionalExpressionBuilder withFalseExpression(
            @NotNull KekropExpression falseExpression) {
        this.falseExpression = falseExpression;
        return this;
    }

    /**
     * Builds the {@link ConditionalExpression}.
     *
     * @return the built conditional expression
     * @throws KekropStructureException if the builder is in an invalid state
     */
    @NotNull
    public ConditionalExpression build() throws KekropStructureException {
        validate();
        return new ConditionalExpression(condition, trueExpression, falseExpression);
    }

    private void validate() throws KekropStructureException {
        if (condition == null) {
            throw new KekropStructureException("condition must be set");
        }
        if (trueExpression == null) {
            throw new KekropStructureException("trueExpression must be set");
        }
        if (falseExpression == null) {
            throw new KekropStructureException("falseExpression must be set");
        }
    }
}
