package org.kekrop.model.ast.expression.literal.boolean_;

import org.kekrop.model.ast.expression.KekropExpression;

/**
 * An expression representing a boolean literal ({@code true} or {@code false}).
 */
public final class BooleanLiteralExpression implements KekropExpression {
    private final boolean value;

    BooleanLiteralExpression(boolean value) {
        this.value = value;
    }

    public boolean getValue() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        BooleanLiteralExpression that = (BooleanLiteralExpression) o;
        return value == that.value;
    }

    @Override
    public int hashCode() {
        return Boolean.hashCode(value);
    }
}
