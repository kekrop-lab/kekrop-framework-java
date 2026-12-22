package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
 * returns a sized array creation {@code new T[n]} (or {@code new T[a][b]}) is lowered to the size(s) then
 * {@code NEWARRAY} (primitive element), {@code ANEWARRAY} (reference element) or {@code MULTIANEWARRAY}
 * (two-plus dimensions), passes {@code BytecodeAssertions}, then loads and returns the allocated array.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8): the returned array has the
 * expected element type, length and (zero/null) default contents. The initializer form ({@code new T[]{…}})
 * and array element access are later sub-slices.
 */
@DisplayName("generated bodies creating sized arrays execute as built")
class GeneratedBodyNewArrayTest {

    // BYTECODE-CREATION-2
    @Test
    @DisplayName("return new int[3] — NEWARRAY T_INT")
    void createsPrimitiveIntArray() throws Exception {
        KekropExpression creation = newArray(simpleType(SimpleTypeEnum.INT), intLiteral(3));
        Object result = compute("ints", arrayType(simpleType(SimpleTypeEnum.INT)), creation);
        assertThat((int[]) result).containsExactly(0, 0, 0);
    }

    @Test
    @DisplayName("return new long[4] — NEWARRAY T_LONG (a category-2 element type)")
    void createsPrimitiveLongArray() throws Exception {
        KekropExpression creation = newArray(simpleType(SimpleTypeEnum.LONG), intLiteral(4));
        Object result = compute("longs", arrayType(simpleType(SimpleTypeEnum.LONG)), creation);
        assertThat((long[]) result).containsExactly(0L, 0L, 0L, 0L);
    }

    // BYTECODE-CREATION-2
    @Test
    @DisplayName("return new String[2] — ANEWARRAY java/lang/String")
    void createsReferenceArray() throws Exception {
        KekropExpression creation = newArray(complexType("java.lang.String"), intLiteral(2));
        Object result = compute("strings", arrayType(complexType("java.lang.String")), creation);
        assertThat((String[]) result).containsExactly(null, null);
    }

    // BYTECODE-CREATION-2
    @Test
    @DisplayName("return new int[2][3] — MULTIANEWARRAY [[I 2")
    void createsMultiDimensionArray() throws Exception {
        KekropExpression creation =
                newArray(simpleType(SimpleTypeEnum.INT), intLiteral(2), intLiteral(3));
        Object result =
                compute("grid", arrayType(arrayType(simpleType(SimpleTypeEnum.INT))), creation);
        int[][] grid = (int[][]) result;
        assertThat(grid).hasNumberOfRows(2);
        assertThat(grid[0]).containsExactly(0, 0, 0);
    }

    // BYTECODE-CREATION-2
    @Test
    @DisplayName("new int[3L] — a non-int dimension is guarded and fails fast")
    void nonIntDimensionFailsFast() {
        KekropExpression longDimension = new LongLiteralExpressionBuilder().withValue(3L).build();
        KekropPlainClass model =
                classReturning(
                        "longDimension",
                        arrayType(simpleType(SimpleTypeEnum.INT)),
                        newArray(simpleType(SimpleTypeEnum.INT), longDimension));

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("array dimension must be an int");
    }

    // BYTECODE-CREATION-2
    @Test
    @DisplayName(
            "new int[2]{1, 2} — explicit dimensions mixed with an initializer are ambiguous and fail fast")
    void dimensionsMixedWithInitializerFailFast() {
        KekropExpression ambiguous =
                new NewArrayExpressionBuilder()
                        .withType(simpleType(SimpleTypeEnum.INT))
                        .withDimension(intLiteral(2))
                        .withInitializer(intLiteral(1))
                        .withInitializer(intLiteral(2))
                        .build();
        KekropPlainClass model =
                classReturning("ambiguous", arrayType(simpleType(SimpleTypeEnum.INT)), ambiguous);

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("either explicit dimensions or an initializer");
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /** A public class with one static method {@code <returnType> run() { return <value>; }}, not written yet. */
    private static KekropPlainClass classReturning(
            String name, KekropType returnType, KekropExpression value) {
        String binaryName = "org.kekrop.bytecode.generated.NewArrayFail_" + name;
        KekropPlainMethod method =
                new KekropPlainMethodBuilder("run", returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(new ReturnStatementBuilder().withExpression(value).build())
                        .build();
        return new KekropPlainClassBuilder()
                .withQName(binaryName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withMethod(method)
                .build();
    }

    /**
     * Builds a static method {@code <returnType> name() { return <value>; }}, writes/verifies/loads the class,
     * and invokes the method reflectively (the execution oracle).
     */
    private static Object compute(String name, KekropType returnType, KekropExpression value)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.NewArray_" + name;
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

    private static KekropExpression newArray(
            KekropType elementType, KekropExpression... dimensions) {
        NewArrayExpressionBuilder builder = new NewArrayExpressionBuilder().withType(elementType);
        for (KekropExpression dimension : dimensions) {
            builder.withDimension(dimension);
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
