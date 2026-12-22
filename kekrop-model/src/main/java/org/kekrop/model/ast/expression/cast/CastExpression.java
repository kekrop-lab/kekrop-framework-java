package org.kekrop.model.ast.expression.cast;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents a type casting expression (e.g., {@code (String) obj}).
 */
public final class CastExpression implements KekropExpression {
    @NotNull private final KekropType type;
    @NotNull private final KekropExpression expression;

    CastExpression(@NotNull KekropType type, @NotNull KekropExpression expression) {
        this.type = type;
        this.expression = expression;
    }

    @NotNull
    public KekropType getType() {
        return type;
    }

    @NotNull
    public KekropExpression getExpression() {
        return expression;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CastExpression that = (CastExpression) o;
        return Objects.equals(type, that.type) && Objects.equals(expression, that.expression);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, expression);
    }
}
