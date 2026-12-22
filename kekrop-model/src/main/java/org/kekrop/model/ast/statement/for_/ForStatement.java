package org.kekrop.model.ast.statement.for_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a standard {@code for} loop.
 */
public final class ForStatement implements KekropStatement {
    private final KekropStatement initialization;
    private final KekropExpression condition;
    private final KekropExpression update;
    private final KekropStatement body;

    ForStatement(
            @Nullable KekropStatement initialization,
            @Nullable KekropExpression condition,
            @Nullable KekropExpression update,
            @NotNull KekropStatement body) {
        this.initialization = initialization;
        this.condition = condition;
        this.update = update;
        this.body = body;
    }

    @Nullable
    public KekropStatement getInitialization() {
        return initialization;
    }

    @Nullable
    public KekropExpression getCondition() {
        return condition;
    }

    @Nullable
    public KekropExpression getUpdate() {
        return update;
    }

    @NotNull
    public KekropStatement getBody() {
        return body;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ForStatement that = (ForStatement) o;
        return Objects.equals(initialization, that.initialization)
                && Objects.equals(condition, that.condition)
                && Objects.equals(update, that.update)
                && Objects.equals(body, that.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(initialization, condition, update, body);
    }
}
