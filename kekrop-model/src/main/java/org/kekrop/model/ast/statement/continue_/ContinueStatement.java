package org.kekrop.model.ast.statement.continue_;

import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a {@code continue} statement.
 */
public final class ContinueStatement implements KekropStatement {
    static final ContinueStatement INSTANCE = new ContinueStatement();

    private ContinueStatement() {}

    @Override
    public boolean equals(Object o) {
        return this == o || (o != null && getClass() == o.getClass());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
