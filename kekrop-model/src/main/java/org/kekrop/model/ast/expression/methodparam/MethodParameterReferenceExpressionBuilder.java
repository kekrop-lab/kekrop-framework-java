package org.kekrop.model.ast.expression.methodparam;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;

/**
 * A builder for {@link MethodParameterReferenceExpression}.
 */
public final class MethodParameterReferenceExpressionBuilder {
    /**
     * Constructs a new {@code MethodParameterReferenceExpressionBuilder}.
     */
    public MethodParameterReferenceExpressionBuilder() {}

    private KekropMethodParameter methodParameter;

    @NotNull
    public MethodParameterReferenceExpressionBuilder withMethodParameter(
            @NotNull KekropMethodParameter methodParameter) {
        this.methodParameter = methodParameter;
        return this;
    }

    /**
     * Builds and returns a {@link MethodParameterReferenceExpression} instance.
     *
     * @return the constructed method parameter reference expression
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public MethodParameterReferenceExpression build() throws KekropStructureException {
        validate();
        return new MethodParameterReferenceExpression(methodParameter);
    }

    private void validate() throws KekropStructureException {
        if (methodParameter == null) {
            throw new KekropStructureException("methodParameter must be set");
        }
    }
}
