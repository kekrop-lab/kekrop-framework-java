package org.kekrop.model.ast.statement.break_;

import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a {@code break} statement.
 */
public final class BreakStatement implements KekropStatement {
    static final BreakStatement INSTANCE = new BreakStatement();

    private BreakStatement() {}

    @Override
    public boolean equals(Object o) {
        return this == o || (o != null && getClass() == o.getClass());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
