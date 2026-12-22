package org.kekrop.model.ast.statement.break_;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link BreakStatement}.
 */
public final class BreakStatementBuilder {
    /**
     * Constructs a new {@code BreakStatementBuilder}.
     */
    public BreakStatementBuilder() {}

    @NotNull
    public BreakStatement build() {
        return BreakStatement.INSTANCE;
    }
}
