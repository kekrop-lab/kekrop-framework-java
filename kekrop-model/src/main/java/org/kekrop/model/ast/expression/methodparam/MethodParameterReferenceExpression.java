package org.kekrop.model.ast.expression.methodparam;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;

/**
 * An expression that references a method parameter.
 */
public final class MethodParameterReferenceExpression implements KekropExpression {
    private final KekropMethodParameter methodParameter;

    MethodParameterReferenceExpression(@NotNull KekropMethodParameter methodParameter) {
        this.methodParameter = methodParameter;
    }

    @NotNull
    public KekropMethodParameter getMethodParameter() {
        return methodParameter;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        MethodParameterReferenceExpression that = (MethodParameterReferenceExpression) o;
        return Objects.equals(methodParameter, that.methodParameter);
    }

    @Override
    public int hashCode() {
        return Objects.hash(methodParameter);
    }
}
