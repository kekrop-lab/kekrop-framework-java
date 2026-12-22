package org.kekrop.model.ast.expression.literal.long_;

import org.kekrop.model.ast.expression.KekropExpression;

/**
 * An expression representing a long literal (e.g., {@code 42L}).
 */
public final class LongLiteralExpression implements KekropExpression {
    private final long value;

    LongLiteralExpression(long value) {
        this.value = value;
    }

    public long getValue() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        LongLiteralExpression that = (LongLiteralExpression) o;
        return value == that.value;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(value);
    }
}
