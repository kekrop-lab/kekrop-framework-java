package org.kekrop.model.ast.statement.if_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents an {@code if} statement.
 */
public final class IfStatement implements KekropStatement {
    @NotNull private final KekropExpression condition;
    @NotNull private final KekropStatement thenStatement;
    @Nullable private final KekropStatement elseStatement;

    IfStatement(
            @NotNull KekropExpression condition,
            @NotNull KekropStatement thenStatement,
            @Nullable KekropStatement elseStatement) {
        this.condition = condition;
        this.thenStatement = thenStatement;
        this.elseStatement = elseStatement;
    }

    @NotNull
    public KekropExpression getCondition() {
        return condition;
    }

    @NotNull
    public KekropStatement getThenStatement() {
        return thenStatement;
    }

    @Nullable
    public KekropStatement getElseStatement() {
        return elseStatement;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        IfStatement that = (IfStatement) o;
        return Objects.equals(condition, that.condition)
                && Objects.equals(thenStatement, that.thenStatement)
                && Objects.equals(elseStatement, that.elseStatement);
    }

    @Override
    public int hashCode() {
        return Objects.hash(condition, thenStatement, elseStatement);
    }
}
