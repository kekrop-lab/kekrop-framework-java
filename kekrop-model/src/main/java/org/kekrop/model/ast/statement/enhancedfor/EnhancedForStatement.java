package org.kekrop.model.ast.statement.enhancedfor;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents an enhanced for-each loop.
 */
public final class EnhancedForStatement implements KekropStatement {
    private final KekropLocalVariable variable;
    private final KekropExpression iterable;
    private final KekropStatement body;

    EnhancedForStatement(
            @NotNull KekropLocalVariable variable,
            @NotNull KekropExpression iterable,
            @NotNull KekropStatement body) {
        this.variable = variable;
        this.iterable = iterable;
        this.body = body;
    }

    @NotNull
    public KekropLocalVariable getVariable() {
        return variable;
    }

    @NotNull
    public KekropExpression getIterable() {
        return iterable;
    }

    @NotNull
    public KekropStatement getBody() {
        return body;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        EnhancedForStatement that = (EnhancedForStatement) o;
        return Objects.equals(variable, that.variable)
                && Objects.equals(iterable, that.iterable)
                && Objects.equals(body, that.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(variable, iterable, body);
    }
}
