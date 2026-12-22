package org.kekrop.model.ast.expression.instanceof_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents an {@code instanceof} expression, optionally with a pattern variable.
 */
public final class InstanceOfExpression implements KekropExpression {
    @NotNull private final KekropExpression expression;
    @NotNull private final KekropType type;
    @Nullable private final String patternVariableName;

    InstanceOfExpression(
            @NotNull KekropExpression expression,
            @NotNull KekropType type,
            @Nullable String patternVariableName) {
        this.expression = expression;
        this.type = type;
        this.patternVariableName = patternVariableName;
    }

    @NotNull
    public KekropExpression getExpression() {
        return expression;
    }

    @NotNull
    public KekropType getType() {
        return type;
    }

    @Nullable
    public String getPatternVariableName() {
        return patternVariableName;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        InstanceOfExpression that = (InstanceOfExpression) o;
        return Objects.equals(expression, that.expression)
                && Objects.equals(type, that.type)
                && Objects.equals(patternVariableName, that.patternVariableName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(expression, type, patternVariableName);
    }
}
