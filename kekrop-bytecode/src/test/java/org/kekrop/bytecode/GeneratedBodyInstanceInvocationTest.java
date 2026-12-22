package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body
 * that invokes an <em>instance</em> method on a {@code this} receiver is lowered to a receiver load plus the
 * derived invoke opcode ({@code invokevirtual} for an ordinary instance method, {@code invokespecial} for a
 * {@code private} one), passes {@code BytecodeAssertions}, then loads and executes with the expected
 * result. Also exercises a bare expression-statement call, whose discarded result is popped.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8): the invoke opcode, owner and
 * descriptor are fully derived from the modeled callee, so no undocumented contract is involved. Interface
 * owners ({@code invokeinterface}) and {@code super} calls are deferred to a later sub-slice.
 */
@DisplayName("generated bodies invoking instance methods execute as built")
class GeneratedBodyInstanceInvocationTest {

    @Test
    @DisplayName(
            "return this.value() — an ordinary instance call lowers ALOAD 0 then invokevirtual")
    void invokesInstanceMethodVirtually() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Instance_virtual";
        KekropPlainMethod value =
                instanceMethod(
                        binaryName,
                        "value",
                        AccessLevel.PUBLIC,
                        intType(),
                        returnOf(intLiteral(42)));
        KekropExpression call =
                new MethodInvocationExpressionBuilder()
                        .withTarget(thisExpression())
                        .withMethod(value)
                        .build();
        KekropPlainMethod caller =
                instanceMethod(
                        binaryName, "callValue", AccessLevel.PUBLIC, intType(), returnOf(call));

        assertThat(invokeOn(binaryName, "callValue", value, caller)).isEqualTo(42);
    }

    @Test
    @DisplayName(
            "return this.twice(5) — an instance call with an argument: receiver then arg then invokevirtual")
    void invokesInstanceMethodWithArgument() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Instance_virtualArg";
        KekropPlainMethod twice =
                instanceMethodWithParam(
                        binaryName,
                        "twice",
                        AccessLevel.PUBLIC,
                        intType(),
                        param("n", intType()),
                        returnOf(intLiteral(99)));
        KekropExpression call =
                new MethodInvocationExpressionBuilder()
                        .withTarget(thisExpression())
                        .withMethod(twice)
                        .withArgument(intLiteral(5))
                        .build();
        KekropPlainMethod caller =
                instanceMethod(
                        binaryName, "callTwice", AccessLevel.PUBLIC, intType(), returnOf(call));

        assertThat(invokeOn(binaryName, "callTwice", twice, caller)).isEqualTo(99);
    }

    @Test
    @DisplayName("return this.secret() — a private instance method is invoked with invokespecial")
    void invokesPrivateInstanceMethodSpecially() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Instance_special";
        KekropPlainMethod secret =
                instanceMethod(
                        binaryName,
                        "secret",
                        AccessLevel.PRIVATE,
                        intType(),
                        returnOf(intLiteral(7)));
        KekropExpression call =
                new MethodInvocationExpressionBuilder()
                        .withTarget(thisExpression())
                        .withMethod(secret)
                        .build();
        KekropPlainMethod caller =
                instanceMethod(
                        binaryName, "callSecret", AccessLevel.PUBLIC, intType(), returnOf(call));

        assertThat(invokeOn(binaryName, "callSecret", secret, caller)).isEqualTo(7);
    }

    @Test
    @DisplayName(
            "this.sideEffect(); return 11; — a bare-statement call pops its discarded non-void result")
    void bareStatementCallPopsResult() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Instance_barePop";
        KekropPlainMethod sideEffect =
                instanceMethod(
                        binaryName,
                        "sideEffect",
                        AccessLevel.PUBLIC,
                        intType(),
                        returnOf(intLiteral(5)));
        KekropExpression call =
                new MethodInvocationExpressionBuilder()
                        .withTarget(thisExpression())
                        .withMethod(sideEffect)
                        .build();
        KekropPlainMethod caller =
                instanceMethod(
                        binaryName,
                        "run",
                        AccessLevel.PUBLIC,
                        intType(),
                        call,
                        returnOf(intLiteral(11)));

        assertThat(invokeOn(binaryName, "run", sideEffect, caller)).isEqualTo(11);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /**
     * Builds a class with a default constructor plus {@code helper} and {@code caller}, writes/verifies/loads
     * it, instantiates it, and invokes {@code callerName} on the instance (the execution oracle).
     */
    private static Object invokeOn(
            String binaryName,
            String callerName,
            KekropPlainMethod helper,
            KekropPlainMethod caller)
            throws Exception {
        KekropConstructor defaultConstructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(defaultConstructor)
                        .withMethod(helper)
                        .withMethod(caller)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        java.lang.reflect.Method method = loaded.getDeclaredMethod(callerName);
        method.setAccessible(true);
        return method.invoke(instance);
    }

    private static KekropPlainMethod instanceMethod(
            String binaryName,
            String name,
            AccessLevel accessLevel,
            KekropType returnType,
            KekropStatement... body) {
        return buildInstanceMethod(binaryName, name, accessLevel, returnType, null, body);
    }

    private static KekropPlainMethod instanceMethodWithParam(
            String binaryName,
            String name,
            AccessLevel accessLevel,
            KekropType returnType,
            KekropMethodParameter parameter,
            KekropStatement... body) {
        return buildInstanceMethod(binaryName, name, accessLevel, returnType, parameter, body);
    }

    private static KekropPlainMethod buildInstanceMethod(
            String binaryName,
            String name,
            AccessLevel accessLevel,
            KekropType returnType,
            KekropMethodParameter parameter,
            KekropStatement[] body) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name, returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(accessLevel);
        if (parameter != null) {
            builder.withParameter(parameter);
        }
        for (KekropStatement statement : body) {
            builder.withStatement(statement);
        }
        return builder.build();
    }

    private static KekropExpression thisExpression() {
        return new ThisExpressionBuilder().build();
    }

    private static KekropMethodParameter param(String name, KekropType type) {
        return new KekropMethodParameterBuilder(name, type).build();
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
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
