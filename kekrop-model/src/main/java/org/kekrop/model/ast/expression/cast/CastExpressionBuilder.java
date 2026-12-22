package org.kekrop.model.ast.expression.cast;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.type.KekropType;

/**
 * A builder for {@link CastExpression}.
 */
public final class CastExpressionBuilder {
    /**
     * Constructs a new {@code CastExpressionBuilder}.
     */
    public CastExpressionBuilder() {}

    private KekropType type;
    private KekropExpression expression;

    @NotNull
    public CastExpressionBuilder withType(@NotNull KekropType type) {
        this.type = type;
        return this;
    }

    @NotNull
    public CastExpressionBuilder withExpression(@NotNull KekropExpression expression) {
        this.expression = expression;
        return this;
    }

    @NotNull
    public CastExpression build() throws KekropStructureException {
        if (type == null || expression == null) {
            throw new KekropStructureException("type and expression must be set");
        }
        return new CastExpression(type, expression);
    }
}
