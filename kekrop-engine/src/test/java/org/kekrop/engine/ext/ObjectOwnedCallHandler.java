package org.kekrop.engine.ext;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.super_.SuperExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * The editing handler for the {@code java.lang.Object}-owned external-call end-to-end oracle: it
 * owns {@link ObjectOwnedCallFeature} and adds one method, built entirely as model AST, whose body is a
 * {@code super} call into {@code java.lang.Object}:
 * <pre>{@code
 * public String toString() {
 *     return super.toString();
 * }
 * }</pre>
 * The call is an {@link org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression} whose
 * owner is {@code java.lang.Object} — a type the model can never own — so lowering it forces the engine's
 * real {@code ClasspathExternalCallResolver} to read {@code java/lang/Object.class} through the run's class
 * loader. The {@link org.kekrop.model.ast.expression.super_.SuperExpression} receiver makes the
 * emitted opcode {@code invokespecial}, so the call reaches {@code Object.toString()} instead of re-entering
 * this very override.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class ObjectOwnedCallHandler implements Handler {

    /** The name of the generated method; the oracle asserts its presence and invokes it. */
    public static final String METHOD_NAME = "toString";

    /** The FQN of the external call's owner — the whole point of the oracle. */
    public static final String OWNER_FQN = "java.lang.Object";

    public ObjectOwnedCallHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return ObjectOwnedCallFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropReturnType stringReturn = stringReturn();

        // super.toString() — owner java.lang.Object, receiver `super` => invokespecial on Object.
        KekropExpression superToString =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(new SuperExpressionBuilder().build())
                        .withOwnerType(complexType(OWNER_FQN))
                        .withMethodName(METHOD_NAME)
                        .withReturnType(stringReturn())
                        .build();

        KekropPlainMethod override =
                new KekropPlainMethodBuilder(METHOD_NAME, stringReturn)
                        .withOwnClass(ctx.currentClass())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(superToString).build())
                        .build();

        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(override);
    }

    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropReturnType stringReturn() {
        return new KekropReturnTypeBuilder(complexType("java.lang.String")).build();
    }
}
