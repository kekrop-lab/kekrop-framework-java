package org.kekrop.model.ast.expression.literal.double_;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link DoubleLiteralExpression}.
 */
public final class DoubleLiteralExpressionBuilder {
    /**
     * Constructs a new {@code DoubleLiteralExpressionBuilder}.
     */
    public DoubleLiteralExpressionBuilder() {}

    private double value;

    @NotNull
    public DoubleLiteralExpressionBuilder withValue(double value) {
        this.value = value;
        return this;
    }

    @NotNull
    public DoubleLiteralExpression build() {
        // Double literals have no structural constraints: any IEEE-754 double-precision value is
        // valid.
        return new DoubleLiteralExpression(value);
    }
}
