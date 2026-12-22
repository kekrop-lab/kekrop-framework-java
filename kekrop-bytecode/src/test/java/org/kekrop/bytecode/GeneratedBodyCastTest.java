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
import org.kekrop.model.ast.expression.cast.CastExpression;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body
 * that returns a {@link CastExpression} is lowered to the JVM conversion — a numeric primitive conversion
 * ({@code I2L}/{@code L2I}/{@code I2D}/{@code D2I}/{@code I2B}/…) or a {@code checkcast} for a reference
 * target — passes {@code BytecodeAssertions}, then loads and returns the converted value.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). Boxing/unboxing casts and the
 * two-step narrowing of a {@code long}/{@code float}/{@code double} to {@code byte}/{@code char}/{@code short}
 * are deferred and fail fast.
 */
@DisplayName("generated bodies with casts execute as built")
class GeneratedBodyCastTest {

    // BYTECODE-OPERATORS-3
    @Test
    @DisplayName("return (long) 5 — I2L (widening)")
    void wideningIntToLong() throws Exception {
        assertThat(compute("intToLong", longType(), cast(longType(), intLiteral(5)))).isEqualTo(5L);
    }

    // BYTECODE-OPERATORS-3
    @Test
    @DisplayName("return (int) 9000000000L — L2I (narrowing, truncates)")
    void narrowingLongToInt() throws Exception {
        assertThat(compute("longToInt", intType(), cast(intType(), longLiteral(9_000_000_000L))))
                .isEqualTo((int) 9_000_000_000L);
    }

    @Test
    @DisplayName("return (double) 7 — I2D (widening)")
    void wideningIntToDouble() throws Exception {
        assertThat(compute("intToDouble", doubleType(), cast(doubleType(), intLiteral(7))))
                .isEqualTo(7.0);
    }

    @Test
    @DisplayName("return (int) 3.9 — D2I (narrowing, truncates toward zero)")
    void narrowingDoubleToInt() throws Exception {
        assertThat(compute("doubleToInt", intType(), cast(intType(), doubleLiteral(3.9))))
                .isEqualTo(3);
    }

    // BYTECODE-OPERATORS-3
    @Test
    @DisplayName("return (byte) 300 — I2B (narrowing to byte)")
    void narrowingIntToByte() throws Exception {
        assertThat(compute("intToByte", byteType(), cast(byteType(), intLiteral(300))))
                .isEqualTo((byte) 300);
    }

    // BYTECODE-OPERATORS-3
    @Test
    @DisplayName("return (String) null — CHECKCAST on a reference target")
    void checkcastReference() throws Exception {
        KekropExpression value =
                cast(complexType("java.lang.String"), new NullExpressionBuilder().build());
        assertThat(compute("toString0", complexType("java.lang.String"), value)).isNull();
    }

    // BYTECODE-OPERATORS-3
    @Test
    @DisplayName("return (int) 5 — an int to int cast is a no-op")
    void intToIntCastIsANoOp() throws Exception {
        assertThat(compute("intToInt", intType(), cast(intType(), intLiteral(5)))).isEqualTo(5);
    }

    // BYTECODE-OPERATORS-3
    @Test
    @DisplayName("return (boolean) 1 — a cast to boolean is invalid in Java and fails fast")
    void castToBooleanFailsFast() {
        KekropType booleanType =
                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BOOLEAN).build();

        assertThatThrownBy(
                        () -> compute("toBoolean", booleanType, cast(booleanType, intLiteral(1))))
                .isInstanceOf(BytecodeException.class);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Object compute(String name, KekropType returnType, KekropExpression value)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Cast_" + name;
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

    private static KekropExpression cast(KekropType type, KekropExpression value) {
        return new CastExpressionBuilder().withType(type).withExpression(value).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression longLiteral(long value) {
        return new LongLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression doubleLiteral(double value) {
        return new DoubleLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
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

    private static KekropType byteType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BYTE).build();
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
