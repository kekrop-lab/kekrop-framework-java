package org.kekrop.model.ast.expression.literal.int_;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link IntLiteralExpression}.
 */
public final class IntLiteralExpressionBuilder {
    /**
     * Constructs a new {@code IntLiteralExpressionBuilder}.
     */
    // Empty constructor pinning the public no-arg entry point.
    @SuppressWarnings("EmptyMethod")
    public IntLiteralExpressionBuilder() {}

    private int value;

    @NotNull
    public IntLiteralExpressionBuilder withValue(int value) {
        this.value = value;
        return this;
    }

    @NotNull
    public IntLiteralExpression build() {
        validate();
        return new IntLiteralExpression(value);
    }

    /**
     * Validates the builder state.
     */
    // Intentional empty validate(): int literals have no structural constraints; mirrors the
    // builder pattern's build()->validate() call.
    @SuppressWarnings("EmptyMethod")
    private void validate() {
        // Integer literals have no specific structural constraints in this context,
        // as they can represent any valid 32-bit signed integer.
    }
}
