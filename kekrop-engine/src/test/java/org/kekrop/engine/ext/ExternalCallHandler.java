package org.kekrop.engine.ext;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * The editing handler for the external-call write-back end-to-end oracle: it owns
 * {@link ExternalCallFeature} and adds one instance method, built entirely as model AST, whose body
 * invokes all three external-call kinds and returns their sum:
 * <pre>{@code
 * public int callAll() {
 *     return ExternalCallee.staticOp(10)   // invokestatic    -> 10
 *          + this.virtualOp(20)            // invokevirtual   -> 20
 *          + this.interfaceOp(30);         // invokeinterface -> 30  ( = 60 )
 * }
 * }</pre>
 * Each call is an {@link org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpression} — a
 * call to a foreign method the model does not own — so its invoke opcode is supplied by the write-side
 * {@code ExternalCallResolver} the engine threads into the write-back. The {@code static}
 * call has no receiver; the {@code virtual} and {@code interface} calls take a {@code this} receiver, which
 * is assignable to {@link ExternalCallee} / {@link ExternalCalleeInterface} because the target
 * {@link ExternalCallTarget} extends / implements them.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class ExternalCallHandler implements Handler {

    /** The name of the generated method; the oracle asserts its presence and invokes it. */
    public static final String METHOD_NAME = "callAll";

    /** The {@code invokestatic} argument. */
    public static final int STATIC_ARG = 10;

    /** The {@code invokevirtual} argument. */
    public static final int VIRTUAL_ARG = 20;

    /** The {@code invokeinterface} argument. */
    public static final int INTERFACE_ARG = 30;

    /** The constant the generated method returns; the reload oracle asserts exactly this value. */
    public static final int EXPECTED_VALUE = STATIC_ARG + VIRTUAL_ARG + INTERFACE_ARG;

    public ExternalCallHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return ExternalCallFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropComplexType calleeType = complexType(ExternalCallee.class.getName());
        KekropComplexType interfaceType = complexType(ExternalCalleeInterface.class.getName());

        // invokestatic ExternalCallee.staticOp(I)I — no receiver (target left unset).
        KekropExpression staticCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withOwnerType(calleeType)
                        .withMethodName("staticOp")
                        .withReturnType(intReturn())
                        .withParameterType(intType())
                        .withArgument(intLiteral(STATIC_ARG))
                        .build();

        // invokevirtual ExternalCallee.virtualOp(I)I on `this` (ExternalCallTarget extends
        // ExternalCallee).
        KekropExpression virtualCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(new ThisExpressionBuilder().build())
                        .withOwnerType(calleeType)
                        .withMethodName("virtualOp")
                        .withReturnType(intReturn())
                        .withParameterType(intType())
                        .withArgument(intLiteral(VIRTUAL_ARG))
                        .build();

        // invokeinterface ExternalCalleeInterface.interfaceOp(I)I on `this` (the target implements
        // it).
        KekropExpression interfaceCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(new ThisExpressionBuilder().build())
                        .withOwnerType(interfaceType)
                        .withMethodName("interfaceOp")
                        .withReturnType(intReturn())
                        .withParameterType(intType())
                        .withArgument(intLiteral(INTERFACE_ARG))
                        .build();

        KekropExpression sum = plus(plus(staticCall, virtualCall), interfaceCall);

        KekropPlainMethod method =
                new KekropPlainMethodBuilder(METHOD_NAME, intReturn())
                        .withOwnClass(ctx.currentClass())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new ReturnStatementBuilder().withExpression(sum).build())
                        .build();

        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(method);
    }

    private static KekropExpression plus(
            @NotNull KekropExpression left, @NotNull KekropExpression right) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(left)
                .withOperator(BinaryOperator.PLUS)
                .withRight(right)
                .build();
    }

    private static KekropComplexType complexType(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropReturnType intReturn() {
        return new KekropReturnTypeBuilder(intType()).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }
}
