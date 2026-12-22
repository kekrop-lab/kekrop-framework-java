package org.kekrop.model.ast.statement.variable.definition;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a variable definition (declaration + initialization).
 */
public final class VariableDefinitionStatement implements KekropStatement {
    private final KekropLocalVariable localVariable;
    private final KekropExpression initializer;

    VariableDefinitionStatement(
            @NotNull KekropLocalVariable localVariable, @NotNull KekropExpression initializer) {
        this.localVariable = localVariable;
        this.initializer = initializer;
    }

    @NotNull
    public KekropLocalVariable getLocalVariable() {
        return localVariable;
    }

    @NotNull
    public KekropExpression getInitializer() {
        return initializer;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        VariableDefinitionStatement that = (VariableDefinitionStatement) o;
        return Objects.equals(localVariable, that.localVariable)
                && Objects.equals(initializer, that.initializer);
    }

    @Override
    public int hashCode() {
        return Objects.hash(localVariable, initializer);
    }
}
