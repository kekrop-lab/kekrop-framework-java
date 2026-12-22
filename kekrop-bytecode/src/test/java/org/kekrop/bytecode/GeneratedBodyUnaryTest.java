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
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.operator.UnaryOperator;
import org.kekrop.model.ast.expression.unaryoperation.UnaryOperationExpressionBuilder;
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
 * that returns a <em>unary</em> operation is lowered without branching — {@code -} to a negate opcode
 * ({@code INEG}/{@code LNEG}/{@code FNEG}/{@code DNEG}), {@code ~} to {@code x ^ -1}, {@code !} to
 * {@code b ^ 1}, and unary {@code +} to a no-op — passes {@code BytecodeAssertions}, then loads and
 * returns the computed value.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). {@code ++}/{@code --} (which
 * need an lvalue and prefix/postfix handling) are a later sub-slice.
 */
@DisplayName("generated bodies with unary operations execute as built")
class GeneratedBodyUnaryTest {

    // BYTECODE-OPERATORS-2
    @Test
    @DisplayName("return -5 — INEG")
    void negatesInt() throws Exception {
        assertThat(compute("negInt", intType(), unary(UnaryOperator.MINUS, intLiteral(5))))
                .isEqualTo(-5);
    }

    // BYTECODE-OPERATORS-2
    @Test
    @DisplayName("return -9000000000L — LNEG")
    void negatesLong() throws Exception {
        KekropExpression op = unary(UnaryOperator.MINUS, longLiteral(9_000_000_000L));
        assertThat(compute("negLong", longType(), op)).isEqualTo(-9_000_000_000L);
    }

    @Test
    @DisplayName("return -3.5 — DNEG")
    void negatesDouble() throws Exception {
        assertThat(
                        compute(
                                "negDouble",
                                doubleType(),
                                unary(UnaryOperator.MINUS, doubleLiteral(3.5))))
                .isEqualTo(-3.5);
    }

    // BYTECODE-OPERATORS-2
    @Test
    @DisplayName("return +7 — unary plus is a no-op")
    void unaryPlusIsNoOp() throws Exception {
        assertThat(compute("plus", intType(), unary(UnaryOperator.PLUS, intLiteral(7))))
                .isEqualTo(7);
    }

    // BYTECODE-OPERATORS-2
    @Test
    @DisplayName("return ~0 — int complement (x ^ -1)")
    void complementsInt() throws Exception {
        assertThat(
                        compute(
                                "cmplInt",
                                intType(),
                                unary(UnaryOperator.BITWISE_COMPLEMENT, intLiteral(0))))
                .isEqualTo(-1);
    }

    @Test
    @DisplayName("return ~5L — long complement (x ^ -1L)")
    void complementsLong() throws Exception {
        KekropExpression op = unary(UnaryOperator.BITWISE_COMPLEMENT, longLiteral(5L));
        assertThat(compute("cmplLong", longType(), op)).isEqualTo(-6L);
    }

    // BYTECODE-OPERATORS-2
    @Test
    @DisplayName("return !true — boolean not (b ^ 1)")
    void logicalNot() throws Exception {
        assertThat(compute("not", booleanType(), unary(UnaryOperator.NOT, booleanLiteral(true))))
                .isEqualTo(false);
    }

    // BYTECODE-OPERATORS-2
    @Test
    @DisplayName("!<long> fails fast — IXOR is int-only, no silently-wrong byte-code")
    void logicalNotRejectsNonIntOperand() {
        assertThatThrownBy(() ->
                        compute("notLong", longType(), unary(UnaryOperator.NOT, longLiteral(1L))))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("logical not requires a boolean operand");
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Object compute(String name, KekropType returnType, KekropExpression value)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Unary_" + name;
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

    private static KekropExpression unary(UnaryOperator operator, KekropExpression operand) {
        return new UnaryOperationExpressionBuilder()
                .withOperator(operator)
                .withExpression(operand)
                .build();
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

    private static KekropExpression booleanLiteral(boolean value) {
        return new BooleanLiteralExpressionBuilder().withValue(value).build();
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

    private static KekropType booleanType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BOOLEAN).build();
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
