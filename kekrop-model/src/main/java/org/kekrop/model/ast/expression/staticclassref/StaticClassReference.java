package org.kekrop.model.ast.expression.staticclassref;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * An expression representing a reference to a class used for static members.
 */
public final class StaticClassReference implements KekropExpression {
    @NotNull private final KekropComplexType type;

    StaticClassReference(@NotNull KekropComplexType type) {
        this.type = type;
    }

    @NotNull
    public KekropComplexType getType() {
        return type;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        StaticClassReference that = (StaticClassReference) o;
        return Objects.equals(type, that.type);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type);
    }
}
