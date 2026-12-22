package org.kekrop.model.ast.statement.do_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a do-while loop.
 */
public final class DoWhileStatement implements KekropStatement {
    private final KekropStatement body;
    private final KekropExpression condition;

    DoWhileStatement(@NotNull KekropStatement body, @NotNull KekropExpression condition) {
        this.body = body;
        this.condition = condition;
    }

    @NotNull
    public KekropStatement getBody() {
        return body;
    }

    @NotNull
    public KekropExpression getCondition() {
        return condition;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DoWhileStatement that = (DoWhileStatement) o;
        return Objects.equals(body, that.body) && Objects.equals(condition, that.condition);
    }

    @Override
    public int hashCode() {
        return Objects.hash(body, condition);
    }
}
