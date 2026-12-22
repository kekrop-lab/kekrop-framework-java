package org.kekrop.model.ast.statement.assert_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents an assert statement.
 */
public final class AssertStatement implements KekropStatement {
    private final KekropExpression condition;
    private final KekropExpression detail;

    AssertStatement(@NotNull KekropExpression condition, @Nullable KekropExpression detail) {
        this.condition = condition;
        this.detail = detail;
    }

    @NotNull
    public KekropExpression getCondition() {
        return condition;
    }

    @Nullable
    public KekropExpression getDetail() {
        return detail;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        AssertStatement that = (AssertStatement) o;
        return Objects.equals(condition, that.condition) && Objects.equals(detail, that.detail);
    }

    @Override
    public int hashCode() {
        return Objects.hash(condition, detail);
    }
}
