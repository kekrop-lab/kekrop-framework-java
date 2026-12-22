package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the write-side body back-end: a {@code CastExpression} mixing a primitive
 * and a reference is lowered to a <em>boxing</em> ({@code Wrapper.valueOf}) or an <em>unboxing</em>
 * ({@code Wrapper.<type>Value}) conversion, passes {@code BytecodeAssertions}, then loads and executes with
 * the expected result.
 * <p>
 * Oracle is execution (BYTECODE-OPACITY-8): {@code (Integer) 5} boxes to {@code Integer.valueOf(5)},
 * {@code (Object) 7} boxes (assignable without a checkcast), {@code (int)(Integer) 5} unboxes back to {@code 5},
 * and a {@code long}/{@code Long} round-trip exercises the category-2 wrapper.
 */
@DisplayName("generated bodies with boxing/unboxing casts execute as built")
class GeneratedBodyBoxingCastTest {

    // BYTECODE-OPERATORS-4
    @Test
    @DisplayName("(Integer) 5 — boxing an int via Integer.valueOf")
    void boxesIntToInteger() throws Exception {
        KekropExpression box = cast(reference("java.lang.Integer"), intLiteral(5));
        assertThat(runStatic("Box_integer", "java.lang.Integer", box)).isEqualTo(5);
    }

    @Test
    @DisplayName("(Object) 7 — boxing an int to a wider reference target needs no checkcast")
    void boxesIntToObject() throws Exception {
        KekropExpression box = cast(reference("java.lang.Object"), intLiteral(7));
        assertThat(runStatic("Box_object", "java.lang.Object", box)).isEqualTo(7);
    }

    // BYTECODE-OPERATORS-4
    @Test
    @DisplayName("(int)(Integer) 5 — unboxing via Integer.intValue")
    void unboxesIntegerToInt() throws Exception {
        KekropExpression unbox =
                cast(intType(), cast(reference("java.lang.Integer"), intLiteral(5)));
        assertThat(runStatic("Unbox_int", intType(), unbox)).isEqualTo(5);
    }

    // BYTECODE-OPERATORS-4
    @Test
    @DisplayName("(long)(Long) 9000000000L — category-2 box then unbox round-trip")
    void roundTripsLongThroughWrapper() throws Exception {
        KekropExpression value =
                new LongLiteralExpressionBuilder().withValue(9_000_000_000L).build();
        KekropExpression roundTrip = cast(longType(), cast(reference("java.lang.Long"), value));
        assertThat(runStatic("Box_long", longType(), roundTrip)).isEqualTo(9_000_000_000L);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Object runStatic(String simpleName, String returnQName, KekropExpression value)
            throws Exception {
        return runStatic(simpleName, reference(returnQName), value);
    }

    /** Builds {@code static <ret> compute() { return <value>; }}, writes/verifies/loads it, and invokes it. */
    private static Object runStatic(
            String simpleName, KekropType returnType, KekropExpression value) throws Exception {
        String binaryName = "org.kekrop.bytecode.generated." + simpleName;
        KekropPlainMethod compute =
                new KekropPlainMethodBuilder("compute", returnType(returnType))
                        .withOwnClass(plainOwner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(
                                new org.kekrop.model.ast.statement.return_.ReturnStatementBuilder()
                                        .withExpression(value)
                                        .build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(compute)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        java.lang.reflect.Method method = loaded.getDeclaredMethod("compute");
        method.setAccessible(true);
        return method.invoke(null);
    }

    private static KekropExpression cast(KekropType type, KekropExpression expression) {
        return new CastExpressionBuilder().withType(type).withExpression(expression).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropType reference(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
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

    private static KekropClass<?> plainOwner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
