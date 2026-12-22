package org.kekrop.model.ast.statement.assert_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;

/**
 * A builder for {@link AssertStatement}.
 */
public final class AssertStatementBuilder {
    /**
     * Constructs a new {@code AssertStatementBuilder}.
     */
    public AssertStatementBuilder() {}

    private KekropExpression condition;
    private KekropExpression detail;

    @NotNull
    public AssertStatementBuilder withCondition(@NotNull KekropExpression condition) {
        this.condition = condition;
        return this;
    }

    @NotNull
    public AssertStatementBuilder withDetail(@Nullable KekropExpression detail) {
        this.detail = detail;
        return this;
    }

    @NotNull
    public AssertStatement build() {
        if (condition == null) {
            throw new KekropStructureException("condition must be set");
        }
        return new AssertStatement(condition, detail);
    }
}
