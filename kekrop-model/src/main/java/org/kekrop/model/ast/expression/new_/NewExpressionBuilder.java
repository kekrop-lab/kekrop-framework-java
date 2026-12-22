package org.kekrop.model.ast.expression.new_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * A builder for {@link NewExpression}.
 */
public final class NewExpressionBuilder {
    /**
     * Constructs a new {@code NewExpressionBuilder}.
     */
    public NewExpressionBuilder() {}

    private KekropComplexType type;
    private KekropExpressionList arguments = KekropExpressionList.empty();
    private KekropClass<?> body;

    @NotNull
    public NewExpressionBuilder withType(@NotNull KekropComplexType type) {
        this.type = type;
        return this;
    }

    @NotNull
    public NewExpressionBuilder withArgument(@NotNull KekropExpression argument) {
        if (this.arguments.isReadOnly()) {
            this.arguments = KekropExpressionList.copyOf(this.arguments);
        }
        this.arguments.add(argument);
        return this;
    }

    @NotNull
    public NewExpressionBuilder withBody(@Nullable KekropClass<?> body) {
        this.body = body;
        return this;
    }

    @NotNull
    public NewExpression build() throws KekropStructureException {
        if (type == null) {
            throw new KekropStructureException("type must be set");
        }
        KekropExpressionList sealedArguments = KekropExpressionList.copyOf(arguments);
        sealedArguments.seal();
        return new NewExpression(type, sealedArguments, body);
    }
}
