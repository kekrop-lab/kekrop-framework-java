package org.kekrop.model.ast.expression.methodinv;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.method.KekropMethod;

/**
 * An expression representing a method invocation.
 */
public final class MethodInvocationExpression implements KekropExpression {
    @Nullable private final KekropExpression target;
    @NotNull private final KekropMethod method;
    @NotNull private final ReadOnlyKekropExpressionList arguments;

    MethodInvocationExpression(
            @Nullable KekropExpression target,
            @NotNull KekropMethod method,
            @NotNull ReadOnlyKekropExpressionList arguments) {
        this.target = target;
        this.method = method;
        this.arguments = arguments;
    }

    @Nullable
    public KekropExpression getTarget() {
        return target;
    }

    @NotNull
    public KekropMethod getMethod() {
        return method;
    }

    @NotNull
    public ReadOnlyKekropExpressionList getArguments() {
        return arguments;
    }

    /**
     * Equality and {@link #hashCode()} delegate to the content-only equality of the underlying
     * {@code Kekrop*} collection(s), which intentionally ignores each collection's concrete kind
     * (see {@code KekropList}/{@code KekropMap}). Two otherwise-identical nodes whose collections
     * differ only in <em>kind</em>, not contents, can therefore collide; avoid relying on
     * cross-kind distinctness when using this node as a {@code Set} element or {@code Map} key.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        MethodInvocationExpression that = (MethodInvocationExpression) o;
        return Objects.equals(target, that.target)
                && Objects.equals(method, that.method)
                && Objects.equals(arguments, that.arguments);
    }

    @Override
    public int hashCode() {
        return Objects.hash(target, method, arguments);
    }
}
