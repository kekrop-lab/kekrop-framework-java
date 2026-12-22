package org.kekrop.model.ast.expression.this_;

import org.kekrop.model.ast.expression.KekropExpression;

/**
 * Represents the {@code this} expression.
 */
public final class ThisExpression implements KekropExpression {
    static final ThisExpression INSTANCE = new ThisExpression();

    private ThisExpression() {}

    @Override
    public boolean equals(Object o) {
        return this == o || (o != null && getClass() == o.getClass());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
