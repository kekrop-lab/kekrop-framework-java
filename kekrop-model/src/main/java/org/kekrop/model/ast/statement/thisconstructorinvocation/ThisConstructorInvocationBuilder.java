package org.kekrop.model.ast.statement.thisconstructorinvocation;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.KekropExpressionList;

/**
 * A builder for {@link ThisConstructorInvocation}.
 */
public final class ThisConstructorInvocationBuilder {
    /**
     * Constructs a new {@code ThisConstructorInvocationBuilder}.
     */
    public ThisConstructorInvocationBuilder() {}

    private KekropExpressionList arguments = KekropExpressionList.empty();

    /**
     * Appends one argument to the {@code this(...)} call, preserving insertion order.
     *
     * @param argument the argument expression
     * @return this builder
     */
    @NotNull
    public ThisConstructorInvocationBuilder withArgument(@NotNull KekropExpression argument) {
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
     * Builds and returns a {@link ThisConstructorInvocation} with a sealed copy of the argument list.
     *
     * @return the constructed alternate constructor invocation
     */
    @NotNull
    public ThisConstructorInvocation build() {
        KekropExpressionList sealedArguments = KekropExpressionList.copyOf(arguments);
        sealedArguments.seal();
        return new ThisConstructorInvocation(sealedArguments);
    }
}
