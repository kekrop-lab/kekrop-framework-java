package org.kekrop.model.ast.statement.variable.assignment;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;

/**
 * A builder for {@link VariableAssignmentStatement}.
 */
public final class VariableAssignmentStatementBuilder {
    /**
     * Constructs a new {@code VariableAssignmentStatementBuilder}.
     */
    public VariableAssignmentStatementBuilder() {}

    private KekropExpression target;
    private KekropExpression value;

    @NotNull
    public VariableAssignmentStatementBuilder withTarget(@NotNull KekropExpression target) {
        this.target = target;
        return this;
    }

    @NotNull
    public VariableAssignmentStatementBuilder withValue(@NotNull KekropExpression value) {
        this.value = value;
        return this;
    }

    @NotNull
    public VariableAssignmentStatement build() throws KekropStructureException {
        if (target == null || value == null) {
            throw new KekropStructureException("target and value must be set");
        }
        return new VariableAssignmentStatement(target, value);
    }
}
