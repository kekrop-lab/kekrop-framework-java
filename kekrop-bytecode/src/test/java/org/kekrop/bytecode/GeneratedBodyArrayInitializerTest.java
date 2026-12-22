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
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.newarr.NewArrayExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body that
 * returns an array initializer {@code new T[]{e0, e1, …}} is lowered to the element count, the single-dimension
 * allocation, then a {@code DUP; <index>; <element>; ?ASTORE} per element (the typed store keyed by the element
 * type), passes {@code BytecodeAssertions}, then loads and returns the populated array.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8): the returned array holds exactly
 * the initializer values, in order.
 */
@DisplayName("generated bodies creating initialized arrays execute as built")
class GeneratedBodyArrayInitializerTest {

    // BYTECODE-CREATION-2
    @Test
    @DisplayName("return new int[]{1, 2, 3} — IASTORE per element")
    void initializesIntArray() throws Exception {
        KekropExpression creation =
                arrayInitializer(
                        simpleType(SimpleTypeEnum.INT),
                        intLiteral(1),
                        intLiteral(2),
                        intLiteral(3));
        Object result = compute("ints", arrayType(simpleType(SimpleTypeEnum.INT)), creation);
        assertThat((int[]) result).containsExactly(1, 2, 3);
    }

    @Test
    @DisplayName("return new boolean[]{true, false} — BASTORE per element")
    void initializesBooleanArray() throws Exception {
        KekropExpression creation =
                arrayInitializer(
                        simpleType(SimpleTypeEnum.BOOLEAN),
                        booleanLiteral(true),
                        booleanLiteral(false));
        Object result = compute("flags", arrayType(simpleType(SimpleTypeEnum.BOOLEAN)), creation);
        assertThat((boolean[]) result).containsExactly(true, false);
    }

    @Test
    @DisplayName("return new long[]{7L} — LASTORE (a category-2 element)")
    void initializesLongArray() throws Exception {
        KekropExpression creation =
                arrayInitializer(simpleType(SimpleTypeEnum.LONG), longLiteral(7L));
        Object result = compute("longs", arrayType(simpleType(SimpleTypeEnum.LONG)), creation);
        assertThat((long[]) result).containsExactly(7L);
    }

    // BYTECODE-CREATION-2
    @Test
    @DisplayName("return new String[]{\"a\", \"b\"} — AASTORE per element")
    void initializesReferenceArray() throws Exception {
        KekropExpression creation =
                arrayInitializer(
                        complexType("java.lang.String"), stringLiteral("a"), stringLiteral("b"));
        Object result = compute("strings", arrayType(complexType("java.lang.String")), creation);
        assertThat((String[]) result).containsExactly("a", "b");
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /**
     * Builds a static method {@code <returnType> name() { return <value>; }}, writes/verifies/loads the class,
     * and invokes the method reflectively (the execution oracle).
     */
    private static Object compute(String name, KekropType returnType, KekropExpression value)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ArrayInit_" + name;
        KekropPlainMethod method =
                new KekropPlainMethodBuilder(name, returnType(returnType))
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
        Method loaded = new BytesClassLoader().define(binaryName, bytes).getDeclaredMethod(name);
        return loaded.invoke(null);
    }

    private static KekropExpression arrayInitializer(
            KekropType elementType, KekropExpression... elements) {
        NewArrayExpressionBuilder builder = new NewArrayExpressionBuilder().withType(elementType);
        for (KekropExpression element : elements) {
            builder.withInitializer(element);
        }
        return builder.build();
    }

    private static KekropType arrayType(KekropType componentType) {
        return new KekropArrayTypeBuilder().withType(componentType).build();
    }

    private static KekropType simpleType(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    private static KekropType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression longLiteral(long value) {
        return new LongLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression booleanLiteral(boolean value) {
        return new BooleanLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression stringLiteral(String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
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
