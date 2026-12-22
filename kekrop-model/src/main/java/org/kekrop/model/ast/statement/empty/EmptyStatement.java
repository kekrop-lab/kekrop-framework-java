package org.kekrop.model.ast.statement.empty;

import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents an empty statement (a single semicolon).
 */
public final class EmptyStatement implements KekropStatement {
    EmptyStatement() {}

    @Override
    public boolean equals(Object o) {
        return this == o || (o != null && getClass() == o.getClass());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
