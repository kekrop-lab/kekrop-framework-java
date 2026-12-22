package org.kekrop.model.ast.expression.super_;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link SuperExpression}.
 */
public final class SuperExpressionBuilder {
    /**
     * Constructs a new {@code SuperExpressionBuilder}.
     */
    public SuperExpressionBuilder() {}

    @NotNull
    public SuperExpression build() {
        return SuperExpression.INSTANCE;
    }
}
