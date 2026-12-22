package org.kekrop.model.ast.expression.literal.long_;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link LongLiteralExpression}.
 */
public final class LongLiteralExpressionBuilder {
    /**
     * Constructs a new {@code LongLiteralExpressionBuilder}.
     */
    public LongLiteralExpressionBuilder() {}

    private long value;

    @NotNull
    public LongLiteralExpressionBuilder withValue(long value) {
        this.value = value;
        return this;
    }

    @NotNull
    public LongLiteralExpression build() {
        // Long literals have no structural constraints: any 64-bit signed value is valid.
        return new LongLiteralExpression(value);
    }
}
