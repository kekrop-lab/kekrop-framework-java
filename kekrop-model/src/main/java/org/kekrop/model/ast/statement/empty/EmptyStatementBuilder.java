package org.kekrop.model.ast.statement.empty;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link EmptyStatement}.
 */
public final class EmptyStatementBuilder {
    /**
     * Constructs a new {@code EmptyStatementBuilder}.
     */
    public EmptyStatementBuilder() {}

    @NotNull
    public EmptyStatement build() {
        return new EmptyStatement();
    }
}
