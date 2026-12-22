package org.kekrop.model.ast.statement.variable.definition;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;

/**
 * A builder for {@link VariableDefinitionStatement}.
 */
public final class VariableDefinitionStatementBuilder {
    /**
     * Constructs a new {@code VariableDefinitionStatementBuilder}.
     */
    public VariableDefinitionStatementBuilder() {}

    private KekropLocalVariable localVariable;
    private KekropExpression initializer;

    @NotNull
    public VariableDefinitionStatementBuilder withLocalVariable(
            @NotNull KekropLocalVariable localVariable) {
        this.localVariable = localVariable;
        return this;
    }

    @NotNull
    public VariableDefinitionStatementBuilder withInitializer(
            @NotNull KekropExpression initializer) {
        this.initializer = initializer;
        return this;
    }

    @NotNull
    public VariableDefinitionStatement build() throws KekropStructureException {
        if (localVariable == null || initializer == null) {
            throw new KekropStructureException("localVariable and initializer must be set");
        }
        return new VariableDefinitionStatement(localVariable, initializer);
    }
}
