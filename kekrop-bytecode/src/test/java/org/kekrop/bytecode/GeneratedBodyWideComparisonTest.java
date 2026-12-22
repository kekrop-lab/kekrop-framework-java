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
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.float_.FloatLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.do_.DoWhileStatementBuilder;
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a
 * {@code long}/{@code float}/{@code double} comparison. The JVM has no single branch over two wide operands,
 * so the writer emits a {@code cmp} instruction ({@code LCMP} / {@code FCMP*} / {@code DCMP*}) reducing both
 * operands to an int −1/0/1, then a branch-against-zero ({@code IFEQ}…{@code IFLE}) matching the operator
 * (BYTECODE-FLOW-12). The {@code CMPL} vs {@code CMPG} variant is chosen so a {@code NaN}
 * operand makes the comparison <em>false</em> (JLS §15.20.1) — verified by the explicit {@code NaN} cases.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8): each generated body passes {@code BytecodeAssertions}
 * (full stack-map-frame verification), then loads and runs with the expected result. Comparisons appear both
 * as a <em>value</em> ({@code return a < b}, via {@code materializeBoolean}) and as a <em>condition</em>
 * (an {@code if} and a {@code do-while}, exercising both branch directions).
 */
@DisplayName("long/float/double comparisons execute as built")
class GeneratedBodyWideComparisonTest {

    // BYTECODE-FLOW-12
    @Test
    @DisplayName("long comparisons — all six operators lower through LCMP")
    void longComparisons() throws Exception {
        assertThat(boolFromLong("lEqT", 5L, BinaryOperator.EQUAL, 5L)).isTrue();
        assertThat(boolFromLong("lEqF", 5L, BinaryOperator.EQUAL, 3L)).isFalse();
        assertThat(boolFromLong("lNeT", 5L, BinaryOperator.NOT_EQUAL, 3L)).isTrue();
        assertThat(boolFromLong("lLtT", 3L, BinaryOperator.LESS, 5L)).isTrue();
        assertThat(boolFromLong("lLtF", 5L, BinaryOperator.LESS, 5L)).isFalse();
        assertThat(boolFromLong("lLeT", 5L, BinaryOperator.LESS_EQUAL, 5L)).isTrue();
        assertThat(boolFromLong("lGtT", 9L, BinaryOperator.GREATER, 5L)).isTrue();
        assertThat(boolFromLong("lGeF", 5L, BinaryOperator.GREATER_EQUAL, 9L)).isFalse();
    }

    // BYTECODE-FLOW-12
    @Test
    @DisplayName("float comparisons — all six operators lower through FCMPL/FCMPG")
    void floatComparisons() throws Exception {
        assertThat(boolFromFloat("fEqT", 5.5f, BinaryOperator.EQUAL, 5.5f)).isTrue();
        assertThat(boolFromFloat("fNeT", 5.5f, BinaryOperator.NOT_EQUAL, 3.0f)).isTrue();
        assertThat(boolFromFloat("fLtT", 3.0f, BinaryOperator.LESS, 5.5f)).isTrue();
        assertThat(boolFromFloat("fLeT", 5.5f, BinaryOperator.LESS_EQUAL, 5.5f)).isTrue();
        assertThat(boolFromFloat("fGtT", 9.0f, BinaryOperator.GREATER, 5.5f)).isTrue();
        assertThat(boolFromFloat("fGeF", 5.5f, BinaryOperator.GREATER_EQUAL, 9.0f)).isFalse();
    }

    // BYTECODE-FLOW-12
    @Test
    @DisplayName("double comparisons — all six operators lower through DCMPL/DCMPG")
    void doubleComparisons() throws Exception {
        assertThat(boolFromDouble("dEqT", 5.5, BinaryOperator.EQUAL, 5.5)).isTrue();
        assertThat(boolFromDouble("dNeT", 5.5, BinaryOperator.NOT_EQUAL, 3.0)).isTrue();
        assertThat(boolFromDouble("dLtT", 3.0, BinaryOperator.LESS, 5.5)).isTrue();
        assertThat(boolFromDouble("dLeF", 9.0, BinaryOperator.LESS_EQUAL, 5.5)).isFalse();
        assertThat(boolFromDouble("dGtT", 9.0, BinaryOperator.GREATER, 5.5)).isTrue();
        assertThat(boolFromDouble("dGeT", 5.5, BinaryOperator.GREATER_EQUAL, 5.5)).isTrue();
    }

    // BYTECODE-FLOW-12
    @Test
    @DisplayName("NaN makes < and > both false (FCMPG/FCMPL choice), == false, != true — float")
    void floatNaNComparesFalse() throws Exception {
        assertThat(boolFromFloat("fNanLt", Float.NaN, BinaryOperator.LESS, 1.0f)).isFalse();
        assertThat(boolFromFloat("fNanGt", Float.NaN, BinaryOperator.GREATER, 1.0f)).isFalse();
        assertThat(boolFromFloat("fNanLe", Float.NaN, BinaryOperator.LESS_EQUAL, 1.0f)).isFalse();
        assertThat(boolFromFloat("fNanGe", Float.NaN, BinaryOperator.GREATER_EQUAL, 1.0f))
                .isFalse();
        assertThat(boolFromFloat("fNanEq", Float.NaN, BinaryOperator.EQUAL, Float.NaN)).isFalse();
        assertThat(boolFromFloat("fNanNe", Float.NaN, BinaryOperator.NOT_EQUAL, Float.NaN))
                .isTrue();
    }

    // BYTECODE-FLOW-12
    @Test
    @DisplayName("NaN makes < and > both false (DCMPG/DCMPL choice), == false, != true — double")
    void doubleNaNComparesFalse() throws Exception {
        assertThat(boolFromDouble("dNanLt", Double.NaN, BinaryOperator.LESS, 1.0)).isFalse();
        assertThat(boolFromDouble("dNanGt", Double.NaN, BinaryOperator.GREATER, 1.0)).isFalse();
        assertThat(boolFromDouble("dNanLe", Double.NaN, BinaryOperator.LESS_EQUAL, 1.0)).isFalse();
        assertThat(boolFromDouble("dNanGe", Double.NaN, BinaryOperator.GREATER_EQUAL, 1.0))
                .isFalse();
        assertThat(boolFromDouble("dNanEq", Double.NaN, BinaryOperator.EQUAL, Double.NaN))
                .isFalse();
        assertThat(boolFromDouble("dNanNe", Double.NaN, BinaryOperator.NOT_EQUAL, Double.NaN))
                .isTrue();
    }

    @Test
    @DisplayName("-0.0 == 0.0 is true and -0.0 < 0.0 is false — a value compare, not a bit compare")
    void negativeZeroEqualsPositiveZero() throws Exception {
        // The cmp instructions follow IEEE-754 value ordering, where -0.0 and +0.0 are equal
        // (unlike a
        // bitwise compare). This is the load-bearing distinction between emitting a cmp and
        // comparing bits.
        assertThat(boolFromDouble("dNegZeroEq", -0.0, BinaryOperator.EQUAL, 0.0)).isTrue();
        assertThat(boolFromDouble("dNegZeroLt", -0.0, BinaryOperator.LESS, 0.0)).isFalse();
        assertThat(boolFromFloat("fNegZeroEq", -0.0f, BinaryOperator.EQUAL, 0.0f)).isTrue();
    }

    @Test
    @DisplayName(
            "if (d > 0.0) — a wide comparison in condition context (negated branch); NaN takes the else")
    void wideComparisonInConditionContext() throws Exception {
        assertThat(doubleGuard("condPos", 2.5)).isEqualTo(1);
        assertThat(doubleGuard("condNeg", -2.5)).isEqualTo(0);
        assertThat(doubleGuard("condNaN", Double.NaN)).isEqualTo(0);
    }

    /** {@code double d = seed; if (d > 0.0) return 1; return 0;} */
    private static Integer doubleGuard(String suffix, double seed) throws Exception {
        KekropLocalVariable d = wideLocal("d", doubleType());
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(binary(ref(d), BinaryOperator.GREATER, doubleLiteral(0.0)))
                        .withThenStatement(returnOf(intLiteral(1)))
                        .build();
        return (Integer)
                run(
                        suffix,
                        intType(),
                        define(d, doubleLiteral(seed)),
                        guard,
                        returnOf(intLiteral(0)));
    }

    @Test
    @DisplayName("do { i++ } while (i < 3) — a long comparison driving a back edge (jump-on-true)")
    void wideComparisonInDoWhile() throws Exception {
        // long i = 0; do { i = i + 1; } while (i < 3); return i;  -> 3
        KekropLocalVariable i = wideLocal("i", longType());
        KekropStatement body =
                block(assign(i, binary(ref(i), BinaryOperator.PLUS, longLiteral(1L))));
        KekropStatement loop =
                new DoWhileStatementBuilder()
                        .withBody(body)
                        .withCondition(binary(ref(i), BinaryOperator.LESS, longLiteral(3L)))
                        .build();
        Object result =
                run("doWhileLong", longType(), define(i, longLiteral(0L)), loop, returnOf(ref(i)));
        assertThat(result).isEqualTo(3L);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /** {@code <type> a = left; return a OP rightLiteral;} for a long pair. */
    private static Boolean boolFromLong(String suffix, long left, BinaryOperator op, long right)
            throws Exception {
        KekropLocalVariable a = wideLocal("a", longType());
        KekropExpression cmp = binary(ref(a), op, longLiteral(right));
        return (Boolean) run(suffix, booleanType(), define(a, longLiteral(left)), returnOf(cmp));
    }

    /** {@code float a = left; return a OP rightLiteral;} */
    private static Boolean boolFromFloat(String suffix, float left, BinaryOperator op, float right)
            throws Exception {
        KekropLocalVariable a = wideLocal("a", floatType());
        KekropExpression cmp = binary(ref(a), op, floatLiteral(right));
        return (Boolean) run(suffix, booleanType(), define(a, floatLiteral(left)), returnOf(cmp));
    }

    /** {@code double a = left; return a OP rightLiteral;} */
    private static Boolean boolFromDouble(
            String suffix, double left, BinaryOperator op, double right) throws Exception {
        KekropLocalVariable a = wideLocal("a", doubleType());
        KekropExpression cmp = binary(ref(a), op, doubleLiteral(right));
        return (Boolean) run(suffix, booleanType(), define(a, doubleLiteral(left)), returnOf(cmp));
    }

    private static Object run(String suffix, KekropType returnType, KekropStatement... body)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.WideCmp_" + suffix;
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder("run", returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC);
        for (KekropStatement statement : body) {
            builder.withStatement(statement);
        }
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(builder.build())
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Method method = new BytesClassLoader().define(binaryName, bytes).getDeclaredMethod("run");
        return method.invoke(null);
    }

    private static KekropStatement define(KekropLocalVariable local, KekropExpression initializer) {
        return new VariableDefinitionStatementBuilder()
                .withLocalVariable(local)
                .withInitializer(initializer)
                .build();
    }

    private static KekropStatement assign(KekropLocalVariable local, KekropExpression value) {
        return new VariableAssignmentStatementBuilder()
                .withTarget(ref(local))
                .withValue(value)
                .build();
    }

    private static KekropStatement block(KekropStatement... statements) {
        BlockStatementBuilder builder = new BlockStatementBuilder();
        for (KekropStatement statement : statements) {
            builder.withStatement(statement);
        }
        return builder.build();
    }

    private static KekropExpression binary(
            KekropExpression left, BinaryOperator operator, KekropExpression right) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(left)
                .withOperator(operator)
                .withRight(right)
                .build();
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropExpression ref(KekropLocalVariable local) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(local).build();
    }

    private static KekropLocalVariable wideLocal(String name, KekropType type) {
        return new KekropLocalVariableBuilder(name, type).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression longLiteral(long value) {
        return new LongLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression floatLiteral(float value) {
        return new FloatLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression doubleLiteral(double value) {
        return new DoubleLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropType booleanType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BOOLEAN).build();
    }

    private static KekropType longType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.LONG).build();
    }

    private static KekropType floatType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.FLOAT).build();
    }

    private static KekropType doubleType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.DOUBLE).build();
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
