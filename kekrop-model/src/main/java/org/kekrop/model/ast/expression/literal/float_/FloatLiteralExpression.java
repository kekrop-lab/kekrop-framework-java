package org.kekrop.model.ast.expression.literal.float_;

import org.kekrop.model.ast.expression.KekropExpression;

/**
 * An expression representing a float literal (e.g., {@code 3.14f}).
 */
public final class FloatLiteralExpression implements KekropExpression {
    private final float value;

    FloatLiteralExpression(float value) {
        this.value = value;
    }

    public float getValue() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        FloatLiteralExpression that = (FloatLiteralExpression) o;
        // Float.compare gives a total order: NaN equals NaN and -0.0f differs from 0.0f, so
        // equality
        // tracks the literal's exact bit pattern (consistent with how it is emitted to bytecode).
        return Float.compare(value, that.value) == 0;
    }

    @Override
    public int hashCode() {
        return Float.hashCode(value);
    }
}
