package org.kekrop.model.ast.statement.variable.declaration;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a variable declaration (without initialization).
 */
public final class VariableDeclarationStatement implements KekropStatement {
    @NotNull private final KekropLocalVariable localVariable;

    VariableDeclarationStatement(@NotNull KekropLocalVariable localVariable) {
        this.localVariable = localVariable;
    }

    @NotNull
    public KekropLocalVariable getLocalVariable() {
        return localVariable;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        VariableDeclarationStatement that = (VariableDeclarationStatement) o;
        return Objects.equals(localVariable, that.localVariable);
    }

    @Override
    public int hashCode() {
        return Objects.hash(localVariable);
    }
}
