package org.kekrop.model.ast.statement.superconstructorinvocation;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.KekropExpressionList;

/**
 * A builder for {@link SuperConstructorInvocation}.
 */
public final class SuperConstructorInvocationBuilder {
    /**
     * Constructs a new {@code SuperConstructorInvocationBuilder}.
     */
    public SuperConstructorInvocationBuilder() {}

    private KekropExpressionList arguments = KekropExpressionList.empty();

    /**
     * Appends one argument to the {@code super(...)} call, preserving insertion order.
     *
     * @param argument the argument expression
     * @return this builder
     */
    @NotNull
    public SuperConstructorInvocationBuilder withArgument(@NotNull KekropExpression argument) {
        // Copy-on-write off the shared read-only empty singleton before the first mutation,
        // mirroring the
        // other expression-list-bearing builders (e.g. MethodInvocationExpressionBuilder).
        if (this.arguments.isReadOnly()) {
            this.arguments = KekropExpressionList.copyOf(this.arguments);
        }
        this.arguments.add(argument);
        return this;
    }

    /**
     * Builds and returns a {@link SuperConstructorInvocation} with a sealed copy of the argument list.
     *
     * @return the constructed superclass constructor invocation
     */
    @NotNull
    public SuperConstructorInvocation build() {
        KekropExpressionList sealedArguments = KekropExpressionList.copyOf(arguments);
        sealedArguments.seal();
        return new SuperConstructorInvocation(sealedArguments);
    }
}
