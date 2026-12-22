package org.kekrop.model.ast.expression.arrayaccess;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpression;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpression;
import org.kekrop.model.ast.expression.literal.enum_.EnumLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.null_.NullExpression;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpression;

/**
 * A builder for {@link ArrayAccessExpression}.
 */
public final class ArrayAccessExpressionBuilder {
    /**
     * Constructs a new {@code ArrayAccessExpressionBuilder}.
     */
    public ArrayAccessExpressionBuilder() {}

    private KekropExpression target;
    private KekropExpression index;

    @NotNull
    public ArrayAccessExpressionBuilder withTarget(@NotNull KekropExpression target) {
        this.target = target;
        return this;
    }

    @NotNull
    public ArrayAccessExpressionBuilder withIndex(@NotNull KekropExpression index) {
        this.index = index;
        return this;
    }

    /**
     * Builds and returns an {@link ArrayAccessExpression} instance.
     *
     * @return the constructed array access expression
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public ArrayAccessExpression build() throws KekropStructureException {
        validate();
        return new ArrayAccessExpression(target, index);
    }

    private void validate() throws KekropStructureException {
        if (target == null) {
            throw new KekropStructureException("target must be set");
        }
        if (target instanceof BooleanLiteralExpression
                || target instanceof IntLiteralExpression
                || target instanceof StringLiteralExpression
                || target instanceof EnumLiteralExpression
                || target instanceof ClassLiteralExpression
                || target instanceof NullExpression) {
            throw new KekropStructureException("target cannot be a literal");
        }
        if (index == null) {
            throw new KekropStructureException("index must be set");
        }
        if (index instanceof BooleanLiteralExpression
                || index instanceof StringLiteralExpression
                || index instanceof EnumLiteralExpression
                || index instanceof ClassLiteralExpression
                || index instanceof NullExpression) {
            throw new KekropStructureException(
                    "index must be an integral expression (cannot be Boolean, String, Enum, Class or Null literal)");
        }
    }
}
