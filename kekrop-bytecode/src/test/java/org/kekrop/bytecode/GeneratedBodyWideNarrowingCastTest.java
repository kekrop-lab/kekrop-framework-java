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
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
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
 * Happy-path specification for the write-side body back-end: a {@code CastExpression} narrowing a
 * {@code long}/{@code float}/{@code double} to {@code byte}/{@code char}/{@code short} is lowered as the JVM
 * two-step conversion ({@code L2I}/{@code F2I}/{@code D2I} then {@code I2B}/{@code I2C}/{@code I2S}), passes the JDK verifier through
 * {@code BytecodeAssertions}, then loads and executes with the expected (truncated) result.
 * <p>
 * Oracle is execution (BYTECODE-OPACITY-8); the asserted values are the exact JVM narrowing
 * results: {@code (byte) 300L == 44}, {@code (short) 70000L == 4464}, {@code (char) 65.9 == 'A'},
 * {@code (byte) 130.7 == -126}.
 */
@DisplayName("generated bodies with two-step narrowing casts execute as built")
class GeneratedBodyWideNarrowingCastTest {

    // BYTECODE-OPERATORS-5
    @Test
    @DisplayName("(byte) 300L — L2I then I2B truncates to 44")
    void narrowsLongToByte() throws Exception {
        KekropExpression value = cast(byteType(), longLiteral(300L));
        assertThat(runStatic("Narrow_longByte", byteType(), value)).isEqualTo((byte) 44);
    }

    // BYTECODE-OPERATORS-5
    @Test
    @DisplayName("(short) 70000L — L2I then I2S truncates to 4464")
    void narrowsLongToShort() throws Exception {
        KekropExpression value = cast(shortType(), longLiteral(70_000L));
        assertThat(runStatic("Narrow_longShort", shortType(), value)).isEqualTo((short) 4464);
    }

    // BYTECODE-OPERATORS-5
    @Test
    @DisplayName("(char) 65.9 — D2I then I2C yields 'A'")
    void narrowsDoubleToChar() throws Exception {
        KekropExpression value = cast(charType(), doubleLiteral(65.9));
        assertThat(runStatic("Narrow_doubleChar", charType(), value)).isEqualTo('A');
    }

    // BYTECODE-OPERATORS-5
    @Test
    @DisplayName("(byte) 130.7 — D2I then I2B yields -126")
    void narrowsDoubleToByte() throws Exception {
        KekropExpression value = cast(byteType(), doubleLiteral(130.7));
        assertThat(runStatic("Narrow_doubleByte", byteType(), value)).isEqualTo((byte) -126);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /** Builds {@code static <ret> compute() { return <value>; }}, writes/verifies/loads it, and invokes it. */
    private static Object runStatic(
            String simpleName, KekropType returnType, KekropExpression value) throws Exception {
        String binaryName = "org.kekrop.bytecode.generated." + simpleName;
        KekropPlainMethod compute =
                new KekropPlainMethodBuilder("compute", returnType(returnType))
                        .withOwnClass(plainOwner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(new ReturnStatementBuilder().withExpression(value).build())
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

    private static KekropExpression longLiteral(long value) {
        return new LongLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression doubleLiteral(double value) {
        return new DoubleLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropType byteType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BYTE).build();
    }

    private static KekropType shortType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.SHORT).build();
    }

    private static KekropType charType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.CHAR).build();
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
