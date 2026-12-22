package org.kekrop.model.ast.expression.fieldaccessor;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.field.KekropField;

/**
 * An expression for accessing a field.
 */
public final class FieldAccessorExpression implements KekropExpression {
    private final KekropExpression target;
    private final KekropField field;

    FieldAccessorExpression(@Nullable KekropExpression target, @NotNull KekropField field) {
        this.target = target;
        this.field = field;
    }

    @Nullable
    public KekropExpression getTarget() {
        return target;
    }

    @NotNull
    public KekropField getField() {
        return field;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        FieldAccessorExpression that = (FieldAccessorExpression) o;
        return Objects.equals(target, that.target) && Objects.equals(field, that.field);
    }

    @Override
    public int hashCode() {
        return Objects.hash(target, field);
    }
}
