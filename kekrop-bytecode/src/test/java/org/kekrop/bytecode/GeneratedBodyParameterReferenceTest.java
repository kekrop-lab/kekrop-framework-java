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
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpression;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for <strong>method-parameter reads in a generated body</strong>: a
 * body that reads a method parameter via {@link MethodParameterReferenceExpression} is lowered to the
 * {@code ?LOAD} instruction against the parameter's positional slot (seeded into the slot table before
 * lowering, BYTECODE-METHODS-1), passes {@code BytecodeAssertions}, then loads
 * and executes returning the forwarded argument.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8): there is no read side for a
 * generated body, so each test builds the model AST, writes it, verifies the bytes with
 * {@code BytecodeAssertions}, loads the class with a throwaway {@link BytesClassLoader} and invokes
 * reflectively, asserting the returned value is the argument passed in. This closes the write-side blind spot
 * — no existing {@code GeneratedBody*} test forwards a parameter. Exercised: a static method (parameters
 * start at slot 0), a second parameter (slot offset), a two-slot {@code long} parameter (category-2 width),
 * a parameter read <em>past</em> a leading {@code long} (slot 2, not slot 1), a {@code double} parameter (the
 * second category-2 type, {@code DLOAD}/{@code DRETURN}), a reference parameter (the {@code ALOAD}/
 * {@code ARETURN} opcode fork, distinct from {@code ILOAD}), and an instance method (the {@code this} slot
 * offset — parameters start at slot 1).
 */
@DisplayName("a generated body reading a method parameter executes as built")
class GeneratedBodyParameterReferenceTest {

    // BYTECODE-ACCESS-4
    @Test
    @DisplayName(
            "static int echo(int n) { return n; } — the sole parameter loads from slot 0 (ILOAD 0)")
    void staticEchoesIntParameterFromSlotZero() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Param_staticEchoInt";
        KekropMethodParameter n = param("n", intType());
        KekropPlainMethod echo =
                staticMethod(
                        binaryName,
                        "echo",
                        intType(),
                        new KekropMethodParameter[] {n},
                        returnOf(paramRef(n)));

        Method method = buildAndLoadStatic(binaryName, "echo", echo, int.class);
        assertThat(method.invoke(null, 7)).isEqualTo(7);
    }

    @Test
    @DisplayName(
            "static int second(int a, int b) { return b; } — the second parameter loads from slot 1")
    void staticReadsSecondParameterFromOffsetSlot() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Param_staticSecond";
        KekropMethodParameter a = param("a", intType());
        KekropMethodParameter b = param("b", intType());
        KekropPlainMethod second =
                staticMethod(
                        binaryName,
                        "second",
                        intType(),
                        new KekropMethodParameter[] {a, b},
                        returnOf(paramRef(b)));

        Method method = buildAndLoadStatic(binaryName, "second", second, int.class, int.class);
        assertThat(method.invoke(null, 10, 20)).isEqualTo(20);
    }

    @Test
    @DisplayName(
            "static long echoLong(long n) { return n; } — a category-2 parameter loads via LLOAD/LRETURN")
    void staticEchoesLongParameter() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Param_staticEchoLong";
        KekropMethodParameter n = param("n", longType());
        KekropPlainMethod echo =
                staticMethod(
                        binaryName,
                        "echoLong",
                        longType(),
                        new KekropMethodParameter[] {n},
                        returnOf(paramRef(n)));

        Method method = buildAndLoadStatic(binaryName, "echoLong", echo, long.class);
        assertThat(method.invoke(null, 9_000_000_000L)).isEqualTo(9_000_000_000L);
    }

    // BYTECODE-ACCESS-4
    @Test
    @DisplayName(
            "static int afterLong(long a, int b) { return b; } — b sits at slot 2, past the two-slot long")
    void staticReadsParameterPastTwoSlotLong() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Param_staticAfterLong";
        KekropMethodParameter a = param("a", longType());
        KekropMethodParameter b = param("b", intType());
        KekropPlainMethod afterLong =
                staticMethod(
                        binaryName,
                        "afterLong",
                        intType(),
                        new KekropMethodParameter[] {a, b},
                        returnOf(paramRef(b)));

        Method method =
                buildAndLoadStatic(binaryName, "afterLong", afterLong, long.class, int.class);
        assertThat(method.invoke(null, 9_000_000_000L, 42)).isEqualTo(42);
    }

    @Test
    @DisplayName(
            "static double echoDouble(double d) { return d; } — a second category-2 type loads via DLOAD/DRETURN")
    void staticEchoesDoubleParameter() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Param_staticEchoDouble";
        KekropMethodParameter d = param("d", doubleType());
        KekropPlainMethod echo =
                staticMethod(
                        binaryName,
                        "echoDouble",
                        doubleType(),
                        new KekropMethodParameter[] {d},
                        returnOf(paramRef(d)));

        Method method = buildAndLoadStatic(binaryName, "echoDouble", echo, double.class);
        assertThat(method.invoke(null, 3.5d)).isEqualTo(3.5d);
    }

    @Test
    @DisplayName(
            "static String echoString(String s) { return s; } — a reference parameter loads via ALOAD/ARETURN")
    void staticEchoesReferenceParameter() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Param_staticEchoString";
        KekropMethodParameter s = param("s", stringType());
        KekropPlainMethod echo =
                staticMethod(
                        binaryName,
                        "echoString",
                        stringType(),
                        new KekropMethodParameter[] {s},
                        returnOf(paramRef(s)));

        Method method = buildAndLoadStatic(binaryName, "echoString", echo, String.class);
        Object argument = "forwarded";
        assertThat(method.invoke(null, argument)).isSameAs(argument);
    }

    // BYTECODE-ACCESS-4
    @Test
    @DisplayName(
            "instance int forward(int n) { return n; } — the parameter loads from slot 1, past this")
    void instanceReadsParameterPastThisSlot() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Param_instanceForward";
        KekropMethodParameter n = param("n", intType());
        KekropPlainMethod forward =
                new KekropPlainMethodBuilder("forward", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(n)
                        .withStatement(returnOf(paramRef(n)))
                        .build();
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
                        .withMethod(forward)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        assertThat(loaded.getDeclaredMethod("forward", int.class).invoke(instance, 5)).isEqualTo(5);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Method buildAndLoadStatic(
            String binaryName,
            String methodName,
            KekropPlainMethod method,
            Class<?>... parameterTypes)
            throws Exception {
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(method)
                        .build();
        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        return loaded.getDeclaredMethod(methodName, parameterTypes);
    }

    /** A {@code public static} method with the given parameters and body. */
    private static KekropPlainMethod staticMethod(
            String binaryName,
            String name,
            KekropType returnType,
            KekropMethodParameter[] parameters,
            KekropStatement body) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name, returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC);
        for (KekropMethodParameter parameter : parameters) {
            builder.withParameter(parameter);
        }
        return builder.withStatement(body).build();
    }

    private static KekropMethodParameter param(String name, KekropType type) {
        return new KekropMethodParameterBuilder(name, type).build();
    }

    private static KekropExpression paramRef(KekropMethodParameter parameter) {
        return new MethodParameterReferenceExpressionBuilder()
                .withMethodParameter(parameter)
                .build();
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropType longType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.LONG).build();
    }

    private static KekropType doubleType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.DOUBLE).build();
    }

    private static KekropType stringType() {
        return new KekropComplexTypeBuilder().withQName("java.lang.String").build();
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
