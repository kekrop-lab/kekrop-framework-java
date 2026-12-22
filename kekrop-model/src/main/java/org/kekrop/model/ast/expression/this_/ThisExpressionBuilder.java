package org.kekrop.model.ast.expression.this_;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link ThisExpression}.
 */
public final class ThisExpressionBuilder {
    /**
     * Constructs a new {@code ThisExpressionBuilder}.
     */
    public ThisExpressionBuilder() {}

    @NotNull
    public ThisExpression build() {
        return ThisExpression.INSTANCE;
    }
}
