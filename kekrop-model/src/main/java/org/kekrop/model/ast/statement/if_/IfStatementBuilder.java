package org.kekrop.model.ast.statement.if_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * A builder for {@link IfStatement}.
 */
public final class IfStatementBuilder {
    /**
     * Constructs a new {@code IfStatementBuilder}.
     */
    public IfStatementBuilder() {}

    private KekropExpression condition;
    private KekropStatement thenStatement;
    private KekropStatement elseStatement;

    @NotNull
    public IfStatementBuilder withCondition(@NotNull KekropExpression condition) {
        this.condition = condition;
        return this;
    }

    @NotNull
    public IfStatementBuilder withThenStatement(@NotNull KekropStatement thenStatement) {
        this.thenStatement = thenStatement;
        return this;
    }

    @NotNull
    public IfStatementBuilder withElseStatement(@Nullable KekropStatement elseStatement) {
        this.elseStatement = elseStatement;
        return this;
    }

    /**
     * Builds and returns an {@link IfStatement} instance.
     *
     * @return the constructed if statement
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public IfStatement build() throws KekropStructureException {
        validate();
        return new IfStatement(condition, thenStatement, elseStatement);
    }

    private void validate() {
        if (condition == null || thenStatement == null) {
            throw new KekropStructureException("condition and thenStatement must be set");
        }
    }
}
