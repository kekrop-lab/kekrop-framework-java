package org.kekrop.model.ast.expression.localvar;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;

/**
 * A builder for {@link LocalVariableReferenceExpression}.
 */
public final class LocalVariableReferenceExpressionBuilder {
    /**
     * Constructs a new {@code LocalVariableReferenceExpressionBuilder}.
     */
    public LocalVariableReferenceExpressionBuilder() {}

    private KekropLocalVariable localVariable;

    @NotNull
    public LocalVariableReferenceExpressionBuilder withLocalVariable(
            @NotNull KekropLocalVariable localVariable) {
        this.localVariable = localVariable;
        return this;
    }

    /**
     * Builds and returns a {@link LocalVariableReferenceExpression} instance.
     *
     * @return the constructed local variable reference expression
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public LocalVariableReferenceExpression build() throws KekropStructureException {
        validate();
        return new LocalVariableReferenceExpression(localVariable);
    }

    private void validate() throws KekropStructureException {
        if (localVariable == null) {
            throw new KekropStructureException("localVariable must be set");
        }
    }
}
