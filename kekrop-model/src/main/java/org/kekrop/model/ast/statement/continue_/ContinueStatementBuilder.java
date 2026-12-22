package org.kekrop.model.ast.statement.continue_;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link ContinueStatement}.
 */
public final class ContinueStatementBuilder {
    /**
     * Constructs a new {@code ContinueStatementBuilder}.
     */
    public ContinueStatementBuilder() {}

    @NotNull
    public ContinueStatement build() {
        return ContinueStatement.INSTANCE;
    }
}
