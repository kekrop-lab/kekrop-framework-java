package org.kekrop.model.ast.expression.localvar;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;

/**
 * An expression that references a local variable.
 */
public final class LocalVariableReferenceExpression implements KekropExpression {
    private final KekropLocalVariable localVariable;

    LocalVariableReferenceExpression(@NotNull KekropLocalVariable localVariable) {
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
        LocalVariableReferenceExpression that = (LocalVariableReferenceExpression) o;
        return Objects.equals(localVariable, that.localVariable);
    }

    @Override
    public int hashCode() {
        return Objects.hash(localVariable);
    }
}
