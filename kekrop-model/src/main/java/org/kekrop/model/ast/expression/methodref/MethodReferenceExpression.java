package org.kekrop.model.ast.expression.methodref;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents a method reference (e.g., {@code System.out::println} or {@code String::length}).
 */
public final class MethodReferenceExpression implements KekropExpression {
    private final KekropExpression qualifier;
    private final KekropType typeQualifier;
    private final KekropMethod method;

    MethodReferenceExpression(
            @Nullable KekropExpression qualifier,
            @Nullable KekropType typeQualifier,
            @NotNull KekropMethod method) {
        this.qualifier = qualifier;
        this.typeQualifier = typeQualifier;
        this.method = method;
    }

    @Nullable
    public KekropExpression getQualifier() {
        return qualifier;
    }

    @Nullable
    public KekropType getTypeQualifier() {
        return typeQualifier;
    }

    @NotNull
    public KekropMethod getMethod() {
        return method;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        MethodReferenceExpression that = (MethodReferenceExpression) o;
        return Objects.equals(qualifier, that.qualifier)
                && Objects.equals(typeQualifier, that.typeQualifier)
                && Objects.equals(method, that.method);
    }

    @Override
    public int hashCode() {
        return Objects.hash(qualifier, typeQualifier, method);
    }
}
