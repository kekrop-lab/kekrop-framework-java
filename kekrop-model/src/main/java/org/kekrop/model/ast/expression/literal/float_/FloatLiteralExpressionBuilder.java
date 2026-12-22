package org.kekrop.model.ast.expression.literal.float_;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link FloatLiteralExpression}.
 */
public final class FloatLiteralExpressionBuilder {
    /**
     * Constructs a new {@code FloatLiteralExpressionBuilder}.
     */
    public FloatLiteralExpressionBuilder() {}

    private float value;

    @NotNull
    public FloatLiteralExpressionBuilder withValue(float value) {
        this.value = value;
        return this;
    }

    @NotNull
    public FloatLiteralExpression build() {
        // Float literals have no structural constraints: any IEEE-754 single-precision value is
        // valid.
        return new FloatLiteralExpression(value);
    }
}
