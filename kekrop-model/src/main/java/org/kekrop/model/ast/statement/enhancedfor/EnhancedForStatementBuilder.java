package org.kekrop.model.ast.statement.enhancedfor;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * A builder for {@link EnhancedForStatement}.
 */
public final class EnhancedForStatementBuilder {
    /**
     * Constructs a new {@code EnhancedForStatementBuilder}.
     */
    public EnhancedForStatementBuilder() {}

    private KekropLocalVariable variable;
    private KekropExpression iterable;
    private KekropStatement body;

    @NotNull
    public EnhancedForStatementBuilder withVariable(@NotNull KekropLocalVariable variable) {
        this.variable = variable;
        return this;
    }

    @NotNull
    public EnhancedForStatementBuilder withIterable(@NotNull KekropExpression iterable) {
        this.iterable = iterable;
        return this;
    }

    @NotNull
    public EnhancedForStatementBuilder withBody(@NotNull KekropStatement body) {
        this.body = body;
        return this;
    }

    @NotNull
    public EnhancedForStatement build() {
        if (variable == null) {
            throw new KekropStructureException("variable must be set");
        }
        if (iterable == null) {
            throw new KekropStructureException("iterable must be set");
        }
        if (body == null) {
            throw new KekropStructureException("body must be set");
        }
        return new EnhancedForStatement(variable, iterable, body);
    }
}
