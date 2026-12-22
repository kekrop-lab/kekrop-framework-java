package org.kekrop.model.ast.expression.literal.char_;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link CharLiteralExpression}.
 */
public final class CharLiteralExpressionBuilder {
    /**
     * Constructs a new {@code CharLiteralExpressionBuilder}.
     */
    public CharLiteralExpressionBuilder() {}

    private char value;

    @NotNull
    public CharLiteralExpressionBuilder withValue(char value) {
        this.value = value;
        return this;
    }

    @NotNull
    public CharLiteralExpression build() {
        // Char literals have no structural constraints: any 16-bit UTF-16 code unit is valid.
        return new CharLiteralExpression(value);
    }
}
