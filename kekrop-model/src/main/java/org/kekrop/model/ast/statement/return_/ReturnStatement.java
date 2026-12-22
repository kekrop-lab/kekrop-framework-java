package org.kekrop.model.ast.statement.return_;

import java.util.Objects;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a {@code return} statement.
 */
public final class ReturnStatement implements KekropStatement {
    @Nullable private final KekropExpression expression;

    ReturnStatement(@Nullable KekropExpression expression) {
        this.expression = expression;
    }

    @Nullable
    public KekropExpression getExpression() {
        return expression;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ReturnStatement that = (ReturnStatement) o;
        return Objects.equals(expression, that.expression);
    }

    @Override
    public int hashCode() {
        return Objects.hash(expression);
    }
}
