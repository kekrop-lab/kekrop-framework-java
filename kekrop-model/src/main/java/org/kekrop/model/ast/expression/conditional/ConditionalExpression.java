package org.kekrop.model.ast.expression.conditional;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;

/**
 * Represents a conditional expression (e.g., {@code condition ? trueExpression : falseExpression}).
 */
public final class ConditionalExpression implements KekropExpression {
    @NotNull private final KekropExpression condition;
    @NotNull private final KekropExpression trueExpression;
    @NotNull private final KekropExpression falseExpression;

    ConditionalExpression(
            @NotNull KekropExpression condition,
            @NotNull KekropExpression trueExpression,
            @NotNull KekropExpression falseExpression) {
        this.condition = condition;
        this.trueExpression = trueExpression;
        this.falseExpression = falseExpression;
    }

    @NotNull
    public KekropExpression getCondition() {
        return condition;
    }

    @NotNull
    public KekropExpression getTrueExpression() {
        return trueExpression;
    }

    @NotNull
    public KekropExpression getFalseExpression() {
        return falseExpression;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ConditionalExpression that = (ConditionalExpression) o;
        return Objects.equals(condition, that.condition)
                && Objects.equals(trueExpression, that.trueExpression)
                && Objects.equals(falseExpression, that.falseExpression);
    }

    @Override
    public int hashCode() {
        return Objects.hash(condition, trueExpression, falseExpression);
    }
}
