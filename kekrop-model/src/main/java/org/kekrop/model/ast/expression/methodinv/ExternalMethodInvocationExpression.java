package org.kekrop.model.ast.expression.methodinv;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.list.ReadOnlyKekropTypeList;

/**
 * An expression representing a method invocation for an external method
 * (one for which we don't have a full model).
 */
public final class ExternalMethodInvocationExpression implements KekropExpression {
    private final KekropExpression target;
    private final KekropComplexType ownerType;
    private final String methodName;
    private final KekropReturnType returnType;
    private final ReadOnlyKekropTypeList<?> parameterTypes;
    private final ReadOnlyKekropExpressionList arguments;

    ExternalMethodInvocationExpression(
            @Nullable KekropExpression target,
            @NotNull KekropComplexType ownerType,
            @NotNull String methodName,
            @NotNull KekropReturnType returnType,
            @NotNull ReadOnlyKekropTypeList<?> parameterTypes,
            @NotNull ReadOnlyKekropExpressionList arguments) {
        this.target = target;
        this.ownerType = ownerType;
        this.methodName = methodName;
        this.returnType = returnType;
        this.parameterTypes = parameterTypes;
        this.arguments = arguments;
    }

    @Nullable
    public KekropExpression getTarget() {
        return target;
    }

    @NotNull
    public KekropComplexType getOwnerType() {
        return ownerType;
    }

    @NotNull
    public String getMethodName() {
        return methodName;
    }

    @NotNull
    public KekropReturnType getReturnType() {
        return returnType;
    }

    @NotNull
    public ReadOnlyKekropTypeList<?> getParameterTypes() {
        return parameterTypes;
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
        ExternalMethodInvocationExpression that = (ExternalMethodInvocationExpression) o;
        return Objects.equals(target, that.target)
                && Objects.equals(ownerType, that.ownerType)
                && Objects.equals(methodName, that.methodName)
                && Objects.equals(returnType, that.returnType)
                && Objects.equals(parameterTypes, that.parameterTypes)
                && Objects.equals(arguments, that.arguments);
    }

    @Override
    public int hashCode() {
        return Objects.hash(target, ownerType, methodName, returnType, parameterTypes, arguments);
    }
}
