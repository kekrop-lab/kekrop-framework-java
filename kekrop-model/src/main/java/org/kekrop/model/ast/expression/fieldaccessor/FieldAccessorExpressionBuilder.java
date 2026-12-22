package org.kekrop.model.ast.expression.fieldaccessor;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.field.KekropField;

/**
 * A builder for {@link FieldAccessorExpression}.
 */
public final class FieldAccessorExpressionBuilder {
    /**
     * Constructs a new {@code FieldAccessorExpressionBuilder}.
     */
    public FieldAccessorExpressionBuilder() {}

    private KekropExpression target;
    private KekropField field;

    @NotNull
    public FieldAccessorExpressionBuilder withTarget(@Nullable KekropExpression target) {
        this.target = target;
        return this;
    }

    @NotNull
    public FieldAccessorExpressionBuilder withField(@NotNull KekropField field) {
        this.field = field;
        return this;
    }

    /**
     * Builds and returns a {@link FieldAccessorExpression} instance.
     *
     * @return the constructed field accessor expression
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public FieldAccessorExpression build() throws KekropStructureException {
        validate();
        return new FieldAccessorExpression(target, field);
    }

    private void validate() throws KekropStructureException {
        if (field == null) {
            throw new KekropStructureException("field must be set");
        }
    }
}
