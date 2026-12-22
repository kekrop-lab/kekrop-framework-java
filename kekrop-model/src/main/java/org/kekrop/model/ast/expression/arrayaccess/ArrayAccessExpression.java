package org.kekrop.model.ast.expression.arrayaccess;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;

/**
 * Represents an array access expression (e.g., {@code array[index]}).
 */
public final class ArrayAccessExpression implements KekropExpression {
    private final KekropExpression target;
    private final KekropExpression index;

    ArrayAccessExpression(@NotNull KekropExpression target, @NotNull KekropExpression index) {
        this.target = target;
        this.index = index;
    }

    @NotNull
    public KekropExpression getTarget() {
        return target;
    }

    @NotNull
    public KekropExpression getIndex() {
        return index;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ArrayAccessExpression that = (ArrayAccessExpression) o;
        return Objects.equals(target, that.target) && Objects.equals(index, that.index);
    }

    @Override
    public int hashCode() {
        return Objects.hash(target, index);
    }
}
