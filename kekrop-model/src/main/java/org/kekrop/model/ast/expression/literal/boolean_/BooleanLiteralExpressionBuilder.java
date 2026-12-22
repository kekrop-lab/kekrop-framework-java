package org.kekrop.model.ast.expression.literal.boolean_;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link BooleanLiteralExpression}.
 */
public final class BooleanLiteralExpressionBuilder {
    /**
     * Constructs a new {@code BooleanLiteralExpressionBuilder}.
     */
    public BooleanLiteralExpressionBuilder() {}

    private boolean value;

    @NotNull
    public BooleanLiteralExpressionBuilder withValue(boolean value) {
        this.value = value;
        return this;
    }

    @NotNull
    public BooleanLiteralExpression build() {
        return new BooleanLiteralExpression(value);
    }
}
