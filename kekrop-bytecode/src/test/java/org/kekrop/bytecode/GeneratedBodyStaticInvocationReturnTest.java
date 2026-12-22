package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpression;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body
 * that {@code return}s the result of a <em>static internal method invocation</em>
 * ({@link MethodInvocationExpression} with no target, on a modeled static {@link KekropPlainMethod}) is
 * lowered to {@code invokestatic} plus the value-return opcode, passes {@code BytecodeAssertions}, then
 * loads and returns the callee's result.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8): each class carries a static
 * {@code helper} (its body a literal return) and a static {@code caller} whose body is
 * {@code return helper(args)}. The invoke opcode, owner and descriptor are fully derived from the modeled
 * callee, so no undocumented contract is involved.
 * <p>
 * Scope — static (no-receiver) invocation, as the value of a {@code return}. Instance invocations
 * ({@code invokevirtual}/{@code invokespecial}/{@code invokeinterface}), external invocations
 * ({@code ExternalMethodInvocationExpression}, whose opcode is not yet derivable), bare expression-statement
 * calls, and locals are later sub-slices.
 */
@DisplayName("generated bodies returning a static method invocation execute as built")
class GeneratedBodyStaticInvocationReturnTest {

    @Test
    @DisplayName("return answer() — a no-arg static int call is lowered (invokestatic; IRETURN)")
    void returningNoArgStaticIntCallReturnsCalleeResult() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.StaticCall_noArg";
        KekropPlainMethod helper = staticMethod(binaryName, "answer", intType(), intLiteral(42));
        KekropExpression call = new MethodInvocationExpressionBuilder().withMethod(helper).build();
        KekropPlainMethod caller = staticMethod(binaryName, "callAnswer", intType(), call);

        Method method = buildAndLoad(binaryName, "callAnswer", helper, caller);
        assertThat(method.invoke(null)).isEqualTo(42);
    }

    @Test
    @DisplayName(
            "return ignore(7) — an int-argument static call lowers the arg then invokestatic (I)I")
    void returningIntArgStaticCallReturnsCalleeResult() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.StaticCall_intArg";
        KekropPlainMethod helper =
                staticMethod(
                        binaryName, "ignore", intType(), intLiteral(99), param("x", intType()));
        KekropExpression call =
                new MethodInvocationExpressionBuilder()
                        .withMethod(helper)
                        .withArgument(intLiteral(7))
                        .build();
        KekropPlainMethod caller = staticMethod(binaryName, "callIgnore", intType(), call);

        Method method = buildAndLoad(binaryName, "callIgnore", helper, caller);
        assertThat(method.invoke(null)).isEqualTo(99);
    }

    @Test
    @DisplayName(
            "return big() — a long-returning static call returns via LRETURN with stack height 2")
    void returningLongStaticCallReturnsCalleeResult() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.StaticCall_longReturn";
        KekropPlainMethod helper =
                staticMethod(
                        binaryName,
                        "big",
                        longType(),
                        new LongLiteralExpressionBuilder().withValue(9_000_000_000L).build());
        KekropExpression call = new MethodInvocationExpressionBuilder().withMethod(helper).build();
        KekropPlainMethod caller = staticMethod(binaryName, "callBig", longType(), call);

        Method method = buildAndLoad(binaryName, "callBig", helper, caller);
        assertThat(method.invoke(null)).isEqualTo(9_000_000_000L);
    }

    @Test
    @DisplayName("return takeLong(5L) — a category-2 argument is accounted for in the stack height")
    void returningCallWithLongArgumentReturnsCalleeResult() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.StaticCall_longArg";
        KekropPlainMethod helper =
                staticMethod(
                        binaryName,
                        "takeLong",
                        intType(),
                        intLiteral(7),
                        param("value", longType()));
        KekropExpression call =
                new MethodInvocationExpressionBuilder()
                        .withMethod(helper)
                        .withArgument(new LongLiteralExpressionBuilder().withValue(5L).build())
                        .build();
        KekropPlainMethod caller = staticMethod(binaryName, "callTakeLong", intType(), call);

        Method method = buildAndLoad(binaryName, "callTakeLong", helper, caller);
        assertThat(method.invoke(null)).isEqualTo(7);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /**
     * Builds a plain class carrying {@code helper} and {@code caller}, writes it, verifies the bytes, loads
     * the class and returns the reflective {@link Method} for {@code callerName} (the execution oracle).
     */
    private static Method buildAndLoad(
            String binaryName,
            String callerName,
            KekropPlainMethod helper,
            KekropPlainMethod caller)
            throws Exception {
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(helper)
                        .withMethod(caller)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        return loaded.getDeclaredMethod(callerName);
    }

    /** A {@code public static} method named {@code name} of the given return type whose body is one return. */
    private static KekropPlainMethod staticMethod(
            String binaryName,
            String name,
            KekropType returnType,
            KekropExpression body,
            KekropMethodParameter... parameters) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name, returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(new ReturnStatementBuilder().withExpression(body).build());
        for (KekropMethodParameter parameter : parameters) {
            builder.withParameter(parameter);
        }
        return builder.build();
    }

    private static KekropMethodParameter param(String name, KekropType type) {
        return new KekropMethodParameterBuilder(name, type).build();
    }

    /** A bare plain class with the given qualified name, used only as a member's {@code ownClass}. */
    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropType longType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.LONG).build();
    }

    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
