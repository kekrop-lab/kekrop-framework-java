package org.kekrop.model.ast.expression.methodinv;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.method.KekropMethod;

/**
 * A builder for {@link MethodInvocationExpression}.
 */
public final class MethodInvocationExpressionBuilder {
    /**
     * Constructs a new {@code MethodInvocationExpressionBuilder}.
     */
    public MethodInvocationExpressionBuilder() {}

    private KekropExpression target;
    private KekropMethod method;
    private KekropExpressionList arguments = KekropExpressionList.empty();

    @NotNull
    public MethodInvocationExpressionBuilder withTarget(@Nullable KekropExpression target) {
        this.target = target;
        return this;
    }

    @NotNull
    public MethodInvocationExpressionBuilder withMethod(@NotNull KekropMethod method) {
        this.method = method;
        return this;
    }

    @NotNull
    public MethodInvocationExpressionBuilder withArgument(@NotNull KekropExpression argument) {
        if (this.arguments.isReadOnly()) {
            this.arguments = KekropExpressionList.copyOf(this.arguments);
        }
        this.arguments.add(argument);
        return this;
    }

    /**
     * Builds and returns a {@link MethodInvocationExpression} instance.
     *
     * @return the constructed method invocation expression
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public MethodInvocationExpression build() throws KekropStructureException {
        validate();
        KekropExpressionList sealedArguments = KekropExpressionList.copyOf(arguments);
        sealedArguments.seal();
        return new MethodInvocationExpression(target, method, sealedArguments);
    }

    private void validate() throws KekropStructureException {
        if (method == null) {
            throw new KekropStructureException("method must be set");
        }
    }
}
