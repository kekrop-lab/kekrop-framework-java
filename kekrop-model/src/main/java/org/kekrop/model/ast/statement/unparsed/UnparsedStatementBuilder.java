package org.kekrop.model.ast.statement.unparsed;

import org.jetbrains.annotations.NotNull;

/**
 * A builder for {@link UnparsedStatement}.
 */
public final class UnparsedStatementBuilder {
    /**
     * Constructs a new {@code UnparsedStatementBuilder}.
     */
    public UnparsedStatementBuilder() {}

    /**
     * Builds the opaque-body marker statement.
     *
     * @return a new {@link UnparsedStatement}
     */
    @NotNull
    public UnparsedStatement build() {
        return new UnparsedStatement();
    }
}
