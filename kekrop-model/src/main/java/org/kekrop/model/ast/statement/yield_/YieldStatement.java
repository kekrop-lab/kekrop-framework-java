package org.kekrop.model.ast.statement.yield_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a yield statement for returning values from switch expressions.
 */
public final class YieldStatement implements KekropStatement {
    private final KekropExpression expression;

    YieldStatement(@NotNull KekropExpression expression) {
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
        YieldStatement that = (YieldStatement) o;
        return Objects.equals(expression, that.expression);
    }

    @Override
    public int hashCode() {
        return Objects.hash(expression);
    }
}
