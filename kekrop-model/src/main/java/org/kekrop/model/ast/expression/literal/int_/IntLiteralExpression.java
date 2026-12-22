package org.kekrop.model.ast.expression.literal.int_;

import org.kekrop.model.ast.expression.KekropExpression;

/**
 * An expression representing an integer literal (e.g., {@code 42}).
 */
public final class IntLiteralExpression implements KekropExpression {
    private final int value;

    IntLiteralExpression(int value) {
        this.value = value;
    }

    public int getValue() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        IntLiteralExpression that = (IntLiteralExpression) o;
        return value == that.value;
    }

    @Override
    public int hashCode() {
        return Integer.hashCode(value);
    }
}
