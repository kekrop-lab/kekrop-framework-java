package org.kekrop.model.ast.expression.super_;

import org.kekrop.model.ast.expression.KekropExpression;

/**
 * Represents the {@code super} expression.
 */
public final class SuperExpression implements KekropExpression {
    static final SuperExpression INSTANCE = new SuperExpression();

    private SuperExpression() {}

    @Override
    public boolean equals(Object o) {
        return this == o || (o != null && getClass() == o.getClass());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
