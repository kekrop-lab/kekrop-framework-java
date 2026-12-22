package org.kekrop.model.ast.statement.while_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a {@code while} loop.
 */
public final class WhileStatement implements KekropStatement {
    private final KekropExpression condition;
    private final KekropStatement body;

    WhileStatement(@NotNull KekropExpression condition, @NotNull KekropStatement body) {
        this.condition = condition;
        this.body = body;
    }

    @NotNull
    public KekropExpression getCondition() {
        return condition;
    }

    @NotNull
    public KekropStatement getBody() {
        return body;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        WhileStatement that = (WhileStatement) o;
        return Objects.equals(condition, that.condition) && Objects.equals(body, that.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(condition, body);
    }
}
