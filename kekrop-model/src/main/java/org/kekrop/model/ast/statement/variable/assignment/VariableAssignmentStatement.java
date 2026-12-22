package org.kekrop.model.ast.statement.variable.assignment;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a variable assignment.
 */
public final class VariableAssignmentStatement implements KekropStatement {
    @NotNull private final KekropExpression target;
    @NotNull private final KekropExpression value;

    VariableAssignmentStatement(@NotNull KekropExpression target, @NotNull KekropExpression value) {
        this.target = target;
        this.value = value;
    }

    @NotNull
    public KekropExpression getTarget() {
        return target;
    }

    @NotNull
    public KekropExpression getValue() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        VariableAssignmentStatement that = (VariableAssignmentStatement) o;
        return Objects.equals(target, that.target) && Objects.equals(value, that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(target, value);
    }
}
