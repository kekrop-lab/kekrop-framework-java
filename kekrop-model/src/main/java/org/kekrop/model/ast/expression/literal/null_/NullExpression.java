package org.kekrop.model.ast.expression.literal.null_;

import org.kekrop.model.ast.expression.KekropExpression;

/**
 * An expression representing the {@code null} value.
 */
public final class NullExpression implements KekropExpression {
    static final NullExpression INSTANCE = new NullExpression();

    private NullExpression() {}

    @Override
    public boolean equals(Object o) {
        return this == o || (o != null && getClass() == o.getClass());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
