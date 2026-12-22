package org.kekrop.model.ast.statement.do_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * A builder for {@link DoWhileStatement}.
 */
public final class DoWhileStatementBuilder {
    /**
     * Constructs a new {@code DoWhileStatementBuilder}.
     */
    public DoWhileStatementBuilder() {}

    private KekropStatement body;
    private KekropExpression condition;

    @NotNull
    public DoWhileStatementBuilder withBody(@NotNull KekropStatement body) {
        this.body = body;
        return this;
    }

    @NotNull
    public DoWhileStatementBuilder withCondition(@NotNull KekropExpression condition) {
        this.condition = condition;
        return this;
    }

    @NotNull
    public DoWhileStatement build() {
        if (body == null) {
            throw new KekropStructureException("body must be set");
        }
        if (condition == null) {
            throw new KekropStructureException("condition must be set");
        }
        return new DoWhileStatement(body, condition);
    }
}
