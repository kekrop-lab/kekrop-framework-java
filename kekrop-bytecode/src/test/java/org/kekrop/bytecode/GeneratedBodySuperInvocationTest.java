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
import org.kekrop.model.ast.expression.super_.SuperExpressionBuilder;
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
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Step-B happy-path specification for the write-side body back-end: a generated body invoking
 * {@code super.method()} (a {@link org.kekrop.model.ast.expression.super_.SuperExpression} receiver) is lowered
 * to {@code invokespecial} on the modeled superclass, passes {@code BytecodeAssertions}, then loads and
 * executes with the expected result.
 * <p>
 * The oracle distinguishes super-dispatch from virtual-dispatch: the generated {@code Sub} <em>overrides</em>
 * {@code baseValue()} to return {@code 99}, while {@code callSuper()} returns {@code super.baseValue()}. A
 * correct {@code invokespecial Base.baseValue} yields {@code 42} (the {@link Base} version); a wrongful
 * {@code invokevirtual} would yield {@code 99}.
 */
@DisplayName("generated bodies invoking super.method() lower to invokespecial and execute")
class GeneratedBodySuperInvocationTest {

    /** A real (compiled) superclass on the classpath, so the generated subclass links and runs against it. */
    public static class Base {
        public Base() {}

        // Invoked by the generated body via invokespecial (super.baseValue()), not from Java source
        // .
        @SuppressWarnings("unused")
        public int baseValue() {
            return 42;
        }
    }

    // BYTECODE-CALLS-11
    @Test
    @DisplayName(
            "return super.baseValue() — non-virtual dispatch returns the Base version, not the override")
    void invokesSuperMethodSpecially() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Super_call";
        String baseName = Base.class.getName();

        // The modeled callee Base.baseValue(): a super-call targets the method on the (modeled)
        // superclass.
        KekropPlainMethod baseValue =
                new KekropPlainMethodBuilder("baseValue", returnType(intType()))
                        .withOwnClass(plainOwner(baseName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        // Sub overrides baseValue() to return 99; callSuper() returns super.baseValue() -> must be
        // 42.
        KekropPlainMethod override =
                new KekropPlainMethodBuilder("baseValue", returnType(intType()))
                        .withOwnClass(plainOwner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(returnOf(intLiteral(99)))
                        .build();
        KekropExpression superCall =
                new MethodInvocationExpressionBuilder()
                        .withTarget(new SuperExpressionBuilder().build())
                        .withMethod(baseValue)
                        .build();
        KekropPlainMethod callSuper =
                new KekropPlainMethodBuilder("callSuper", returnType(intType()))
                        .withOwnClass(plainOwner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(returnOf(superCall))
                        .build();

        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType(baseName))
                        // The default constructor's super() targets the owner's superclass
                        // (Base.<init>).
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withOwnClass(plainOwner(binaryName))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withStatement(
                                                new SuperConstructorInvocationBuilder().build())
                                        .build())
                        .withMethod(override)
                        .withMethod(callSuper)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        java.lang.reflect.Method method = loaded.getDeclaredMethod("callSuper");
        method.setAccessible(true);
        assertThat(method.invoke(instance)).isEqualTo(42);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropClass<?> plainOwner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
