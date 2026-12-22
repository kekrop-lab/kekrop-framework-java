package org.kekrop.model.ast.statement.variable.declaration;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;

/**
 * A builder for {@link VariableDeclarationStatement}.
 */
public final class VariableDeclarationStatementBuilder {
    /**
     * Constructs a new {@code VariableDeclarationStatementBuilder}.
     */
    public VariableDeclarationStatementBuilder() {}

    private KekropLocalVariable localVariable;

    @NotNull
    public VariableDeclarationStatementBuilder withLocalVariable(
            @NotNull KekropLocalVariable localVariable) {
        this.localVariable = localVariable;
        return this;
    }

    @NotNull
    public VariableDeclarationStatement build() throws KekropStructureException {
        if (localVariable == null) {
            throw new KekropStructureException("localVariable must be set");
        }
        return new VariableDeclarationStatement(localVariable);
    }
}
