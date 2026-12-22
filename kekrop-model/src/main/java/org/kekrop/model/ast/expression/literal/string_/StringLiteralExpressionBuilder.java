package org.kekrop.model.ast.expression.literal.string_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;

/**
 * A builder for {@link StringLiteralExpression}.
 */
public final class StringLiteralExpressionBuilder {
    /**
     * Constructs a new {@code StringLiteralExpressionBuilder}.
     */
    public StringLiteralExpressionBuilder() {}

    private String value;

    @NotNull
    public StringLiteralExpressionBuilder withValue(@NotNull String value) {
        this.value = value;
        return this;
    }

    @NotNull
    public StringLiteralExpression build() {
        if (value == null) {
            throw new KekropStructureException("value must be set");
        }
        return new StringLiteralExpression(value);
    }
}
