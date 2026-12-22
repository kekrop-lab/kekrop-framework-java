package org.kekrop.model.ast.statement.throw_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a {@code throw} statement.
 */
public final class ThrowStatement implements KekropStatement {
    private final KekropExpression expression;

    ThrowStatement(@NotNull KekropExpression expression) {
        this.expression = expression;
    }

    @NotNull
    public KekropExpression getExpression() {
        return expression;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ThrowStatement that = (ThrowStatement) o;
        return Objects.equals(expression, that.expression);
    }

    @Override
    public int hashCode() {
        return Objects.hash(expression);
    }
}
