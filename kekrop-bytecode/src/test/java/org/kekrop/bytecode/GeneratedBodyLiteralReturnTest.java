package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.math.RoundingMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.class_.ClassLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.enum_.EnumLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body
 * that {@code return}s each of the remaining literal kinds — {@code boolean}, {@code String}, {@code null},
 * a class literal, and an enum constant — is lowered to a {@code Code} attribute, passes the JDK verifier through
 * {@code BytecodeAssertions}, then loads and returns the built value.
 * <p>
 * The oracle is <strong>execution</strong>, not a round-trip (BYTECODE-OPACITY-8/BYTECODE-LOWERING-1): there
 * is no read side for a generated body, so each test builds the model AST, writes it, verifies the bytes,
 * loads the class, invokes reflectively, and asserts the returned value. Each method is {@code static} so
 * the literal case stays independent of the constructor slice (no instance needed to invoke).
 * <p>
 * Scope (carrier: {@link KekropPlainClass} only) — the {@code boolean}/{@code String}/{@code null}/
 * class/enum literal nodes that already exist in {@code kekrop-model}. The {@code long}/{@code float}/
 * {@code double}/{@code char} literals are new model nodes and arrive with 8.2c.
 */
@DisplayName("generated bodies returning the remaining literal kinds execute as built")
class GeneratedBodyLiteralReturnTest {

    // BYTECODE-LOWERING-5
    @Test
    @DisplayName("return true — a boolean literal is lowered (ICONST_1; IRETURN) and returns true")
    void methodReturningBooleanLiteralReturnsThatValue() throws Exception {
        KekropExpression literal = new BooleanLiteralExpressionBuilder().withValue(true).build();
        Method method = generateStaticReturn("flag", simpleType(SimpleTypeEnum.BOOLEAN), literal);
        assertThat(method.invoke(null)).isEqualTo(true);
    }

    // BYTECODE-LOWERING-5
    @Test
    @DisplayName(
            "return \"kekrop\" — a String literal is lowered (LDC; ARETURN) and returns that string")
    void methodReturningStringLiteralReturnsThatValue() throws Exception {
        KekropExpression literal = new StringLiteralExpressionBuilder().withValue("kekrop").build();
        Method method = generateStaticReturn("name", complexType("java.lang.String"), literal);
        assertThat(method.invoke(null)).isEqualTo("kekrop");
    }

    // BYTECODE-LOWERING-5
    @Test
    @DisplayName(
            "return null — the null literal is lowered (ACONST_NULL; ARETURN) and returns null")
    void methodReturningNullLiteralReturnsNull() throws Exception {
        KekropExpression literal = new NullExpressionBuilder().build();
        Method method = generateStaticReturn("nothing", complexType("java.lang.Object"), literal);
        assertThat(method.invoke(null)).isNull();
    }

    // BYTECODE-LOWERING-5
    @Test
    @DisplayName(
            "return String.class — a reference class literal is lowered (LDC type) and returns it")
    void methodReturningReferenceClassLiteralReturnsThatClass() throws Exception {
        KekropExpression literal =
                new ClassLiteralExpressionBuilder()
                        .withType(complexType("java.lang.String"))
                        .build();
        Method method = generateStaticReturn("token", complexType("java.lang.Class"), literal);
        assertThat(method.invoke(null)).isEqualTo(String.class);
    }

    @Test
    @DisplayName(
            "return int.class — a primitive class literal is lowered (getstatic Integer.TYPE) and returns it")
    void methodReturningPrimitiveClassLiteralReturnsThatClass() throws Exception {
        KekropExpression literal =
                new ClassLiteralExpressionBuilder()
                        .withType(simpleType(SimpleTypeEnum.INT))
                        .build();
        Method method =
                generateStaticReturn("primitiveToken", complexType("java.lang.Class"), literal);
        assertThat(method.invoke(null)).isEqualTo(int.class);
    }

    // BYTECODE-LOWERING-5
    @Test
    @DisplayName(
            "return RoundingMode.HALF_UP — an enum literal is lowered (getstatic) and returns the constant")
    void methodReturningEnumLiteralReturnsThatConstant() throws Exception {
        KekropExpression literal =
                new EnumLiteralExpressionBuilder()
                        .withEnumType(complexType("java.math.RoundingMode"))
                        .withEnumConstantName("HALF_UP")
                        .build();
        Method method =
                generateStaticReturn("mode", complexType("java.math.RoundingMode"), literal);
        assertThat(method.invoke(null)).isEqualTo(RoundingMode.HALF_UP);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /**
     * Builds a plain class with one {@code public static} method named {@code methodName} of the given
     * return type whose body is {@code return <value>;}, writes it, verifies the bytes, loads the class and
     * returns the reflective {@link Method} ready to invoke (the execution oracle, {@code
     * BYTECODE-OPACITY-8/BYTECODE-LOWERING-1}).
     */
    private static Method generateStaticReturn(
            String methodName, KekropType returnType, KekropExpression value) throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.LiteralReturn_" + methodName;
        KekropPlainMethod method =
                new KekropPlainMethodBuilder(methodName, returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(new ReturnStatementBuilder().withExpression(value).build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(method)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        return loaded.getDeclaredMethod(methodName);
    }

    /** A bare plain class with the given qualified name, used only as a member's {@code ownClass}. */
    private static org.kekrop.model.ast.class_.KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropSimpleType simpleType(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    /** Wraps a raw type as a method return type. */
    private static org.kekrop.model.ast.returntype.KekropReturnType returnType(KekropType type) {
        return new org.kekrop.model.ast.returntype.KekropReturnTypeBuilder(type).build();
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
