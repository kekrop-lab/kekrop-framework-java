package org.kekrop.model.ast.statement.while_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * A builder for {@link WhileStatement}.
 */
public final class WhileStatementBuilder {
    /**
     * Constructs a new {@code WhileStatementBuilder}.
     */
    public WhileStatementBuilder() {}

    private KekropExpression condition;
    private KekropStatement body;

    @NotNull
    public WhileStatementBuilder withCondition(@NotNull KekropExpression condition) {
        this.condition = condition;
        return this;
    }

    @NotNull
    public WhileStatementBuilder withBody(@NotNull KekropStatement body) {
        this.body = body;
        return this;
    }

    @NotNull
    public WhileStatement build() {
        if (condition == null || body == null) {
            throw new KekropStructureException("condition and body must be set");
        }
        return new WhileStatement(condition, body);
    }
}
