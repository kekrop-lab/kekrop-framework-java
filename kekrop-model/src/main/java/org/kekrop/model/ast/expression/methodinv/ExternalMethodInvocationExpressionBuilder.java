package org.kekrop.model.ast.expression.methodinv;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.list.KekropTypeList;

/**
 * Builder for {@link ExternalMethodInvocationExpression} — an invocation of a method whose declaring
 * type is <em>external</em> (not modelled as a full {@code KekropClass}).
 *
 * <p>Mutators return {@code this} for chaining. {@link #withOwnerType(KekropComplexType)},
 * {@link #withMethodName(String)} and {@link #withReturnType(KekropReturnType)} are mandatory;
 * {@link #build()} fails fast with {@link KekropStructureException} if any is left unset. The
 * parameter-type and argument lists are optional and default to empty.
 *
 * <p>The builder is single-use in spirit and not thread-safe; the node it produces is fully
 * immutable, with its collections {@code seal()}ed by {@link #build()}.
 */
public final class ExternalMethodInvocationExpressionBuilder {
    /**
     * Constructs a new {@code ExternalMethodInvocationExpressionBuilder}.
     */
    public ExternalMethodInvocationExpressionBuilder() {}

    private KekropExpression target;
    private KekropComplexType ownerType;
    private String methodName;
    private KekropReturnType returnType;
    private KekropTypeList<KekropType> parameterTypes = KekropTypeList.empty();
    private KekropExpressionList arguments = KekropExpressionList.empty();

    /**
     * Sets the receiver expression on which the external method is invoked.
     *
     * @param target the receiver expression, or {@code null} when the invocation has no receiver
     *               expression (e.g. a static call)
     * @return this builder
     */
    @NotNull
    public ExternalMethodInvocationExpressionBuilder withTarget(@Nullable KekropExpression target) {
        this.target = target;
        return this;
    }

    /**
     * Sets the declaring type of the external method (the invocation owner). Mandatory.
     *
     * @param ownerType the type that declares the method
     * @return this builder
     */
    @NotNull
    public ExternalMethodInvocationExpressionBuilder withOwnerType(
            @NotNull KekropComplexType ownerType) {
        this.ownerType = ownerType;
        return this;
    }

    /**
     * Sets the name of the invoked method. Mandatory.
     *
     * @param methodName the method name
     * @return this builder
     */
    @NotNull
    public ExternalMethodInvocationExpressionBuilder withMethodName(@NotNull String methodName) {
        this.methodName = methodName;
        return this;
    }

    /**
     * Sets the declared return type of the invoked method. Mandatory.
     *
     * @param returnType the return type
     * @return this builder
     */
    @NotNull
    public ExternalMethodInvocationExpressionBuilder withReturnType(
            @NotNull KekropReturnType returnType) {
        this.returnType = returnType;
        return this;
    }

    /**
     * Appends one formal parameter type to the method's signature, in call order. May be called
     * repeatedly; on first append the shared empty singleton is replaced by a private mutable copy
     * (copy-on-write), so the singleton is never mutated.
     *
     * @param type the parameter type to append
     * @return this builder
     */
    @NotNull
    public ExternalMethodInvocationExpressionBuilder withParameterType(@NotNull KekropType type) {
        if (this.parameterTypes.isReadOnly()) {
            this.parameterTypes = KekropTypeList.copyOf(this.parameterTypes);
        }
        this.parameterTypes.add(type);
        return this;
    }

    /**
     * Appends one argument expression to the invocation, in call order. May be called repeatedly;
     * on first append the shared empty singleton is replaced by a private mutable copy
     * (copy-on-write), so the singleton is never mutated.
     *
     * @param argument the argument expression to append
     * @return this builder
     */
    @NotNull
    public ExternalMethodInvocationExpressionBuilder withArgument(
            @NotNull KekropExpression argument) {
        if (this.arguments.isReadOnly()) {
            this.arguments = KekropExpressionList.copyOf(this.arguments);
        }
        this.arguments.add(argument);
        return this;
    }

    /**
     * Assembles the immutable {@link ExternalMethodInvocationExpression}.
     *
     * <p>The parameter-type and argument lists are defensively copied and {@code seal()}ed, so the
     * resulting node cannot be mutated through any view — including a downcast of its published
     * read-only collections back to a mutable type.
     *
     * @return the assembled, fully immutable node
     * @throws KekropStructureException if {@code ownerType}, {@code methodName} or {@code returnType}
     *                                  was not set
     */
    @NotNull
    public ExternalMethodInvocationExpression build() {
        if (ownerType == null) throw new KekropStructureException("ownerType must be set");
        if (methodName == null) throw new KekropStructureException("methodName must be set");
        if (returnType == null) throw new KekropStructureException("returnType must be set");

        KekropTypeList<KekropType> sealedParameterTypes = KekropTypeList.copyOf(parameterTypes);
        sealedParameterTypes.seal();
        KekropExpressionList sealedArguments = KekropExpressionList.copyOf(arguments);
        sealedArguments.seal();
        return new ExternalMethodInvocationExpression(
                target, ownerType, methodName, returnType, sealedParameterTypes, sealedArguments);
    }
}
