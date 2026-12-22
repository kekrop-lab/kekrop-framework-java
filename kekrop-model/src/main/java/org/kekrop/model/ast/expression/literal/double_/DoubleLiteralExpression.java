package org.kekrop.model.ast.expression.literal.double_;

import org.kekrop.model.ast.expression.KekropExpression;

/**
 * An expression representing a double literal (e.g., {@code 3.14}).
 */
public final class DoubleLiteralExpression implements KekropExpression {
    private final double value;

    DoubleLiteralExpression(double value) {
        this.value = value;
    }

    public double getValue() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DoubleLiteralExpression that = (DoubleLiteralExpression) o;
        // Double.compare gives a total order: NaN equals NaN and -0.0 differs from 0.0, so equality
        // tracks the literal's exact bit pattern (consistent with how it is emitted to bytecode).
        return Double.compare(value, that.value) == 0;
    }

    @Override
    public int hashCode() {
        return Double.hashCode(value);
    }
}
