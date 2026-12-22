package org.kekrop.model.ast.expression.literal.null_;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link NullExpression}.
 */
public final class NullExpressionBuilder {
    /**
     * Constructs a new {@code NullExpressionBuilder}.
     */
    public NullExpressionBuilder() {}

    @NotNull
    public NullExpression build() {
        return NullExpression.INSTANCE;
    }
}
