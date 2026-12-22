package org.kekrop.model.ast.expression.methodref;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.type.KekropType;

/**
 * A builder for {@link MethodReferenceExpression}.
 */
public final class MethodReferenceExpressionBuilder {
    /**
     * Constructs a new {@code MethodReferenceExpressionBuilder}.
     */
    public MethodReferenceExpressionBuilder() {}

    private KekropExpression qualifier;
    private KekropType typeQualifier;
    private KekropMethod method;

    @NotNull
    public MethodReferenceExpressionBuilder withQualifier(@Nullable KekropExpression qualifier) {
        this.qualifier = qualifier;
        return this;
    }

    @NotNull
    public MethodReferenceExpressionBuilder withTypeQualifier(@Nullable KekropType typeQualifier) {
        this.typeQualifier = typeQualifier;
        return this;
    }

    @NotNull
    public MethodReferenceExpressionBuilder withMethod(@NotNull KekropMethod method) {
        this.method = method;
        return this;
    }

    @NotNull
    public MethodReferenceExpression build() {
        if (method == null) {
            throw new KekropStructureException("method must be set");
        }
        return new MethodReferenceExpression(qualifier, typeQualifier, method);
    }
}
