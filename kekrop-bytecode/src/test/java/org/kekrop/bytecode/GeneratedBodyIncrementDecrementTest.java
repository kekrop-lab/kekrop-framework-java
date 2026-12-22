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
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.operator.UnaryOperator;
import org.kekrop.model.ast.expression.unaryoperation.UnaryOperationExpressionBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.for_.ForStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a {@code ++}/{@code --}
 * on a local-variable lvalue. An {@code int} local lowers via {@code iinc} (no operand-stack traffic); any
 * other numeric local via load-op-store (typed {@code 1} + typed add/sub, narrowed back for a sub-int type).
 * Prefix yields the new value, postfix the old. Each generated body passes {@code BytecodeAssertions} (full
 * frame verification), then loads and executes with the expected result.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). Covered: the {@code iinc} fast
 * path (statement via a {@code for}-update, prefix value, postfix value, decrement) and the general
 * load-op-store path (a category-2 {@code long} postfix and {@code double} prefix, and a {@code short} overflow
 * exercising the {@code i2s} narrowing).
 */
@DisplayName("generated bodies with ++/-- execute as built")
class GeneratedBodyIncrementDecrementTest {

    // BYTECODE-FLOW-10
    @Test
    @DisplayName("int i++ as a for-update (iinc statement): sum of 0..4 is 10")
    void intForUpdate() throws Exception {
        // int sum = 0; for (int i = 0; i < 5; i++) { sum = sum + i; } return sum;
        KekropLocalVariable sum = local("sum", intType());
        KekropLocalVariable i = local("i", intType());
        KekropStatement loop =
                new ForStatementBuilder()
                        .withInitialization(define(i, intLiteral(0)))
                        .withCondition(compare(ref(i), BinaryOperator.LESS, intLiteral(5)))
                        .withUpdate(incdec(ref(i), UnaryOperator.INCREMENT, false))
                        .withBody(assign(sum, add(ref(sum), ref(i))))
                        .build();
        assertThat(
                        run(
                                "intForUpdate",
                                intType(),
                                define(sum, intLiteral(0)),
                                loop,
                                returnOf(ref(sum))))
                .isEqualTo(10);
    }

    // BYTECODE-FLOW-10
    @Test
    @DisplayName("int prefix ++i yields the new value")
    void intPrefixValue() throws Exception {
        // int i = 0; int x = ++i; return x * 10 + i;  → i becomes 1, x = 1 → 11
        KekropLocalVariable i = local("i", intType());
        KekropLocalVariable x = local("x", intType());
        Object result =
                run(
                        "intPrefix",
                        intType(),
                        define(i, intLiteral(0)),
                        define(x, incdec(ref(i), UnaryOperator.INCREMENT, true)),
                        returnOf(add(multiply(ref(x), intLiteral(10)), ref(i))));
        assertThat(result).isEqualTo(11);
    }

    // BYTECODE-FLOW-10
    @Test
    @DisplayName("int postfix i++ yields the old value")
    void intPostfixValue() throws Exception {
        // int i = 0; int x = i++; return x * 10 + i;  → x = 0, i becomes 1 → 1
        KekropLocalVariable i = local("i", intType());
        KekropLocalVariable x = local("x", intType());
        Object result =
                run(
                        "intPostfix",
                        intType(),
                        define(i, intLiteral(0)),
                        define(x, incdec(ref(i), UnaryOperator.INCREMENT, false)),
                        returnOf(add(multiply(ref(x), intLiteral(10)), ref(i))));
        assertThat(result).isEqualTo(1);
    }

    // BYTECODE-FLOW-10
    @Test
    @DisplayName("int decrement statement (iinc -1): 5 then i--, i-- is 3")
    void intDecrementStatement() throws Exception {
        // int i = 5; i--; i--; return i;  → 3
        KekropLocalVariable i = local("i", intType());
        Object result =
                run(
                        "intDecrement",
                        intType(),
                        define(i, intLiteral(5)),
                        incdec(ref(i), UnaryOperator.DECREMENT, false),
                        incdec(ref(i), UnaryOperator.DECREMENT, true),
                        returnOf(ref(i)));
        assertThat(result).isEqualTo(3);
    }

    // BYTECODE-FLOW-10
    @Test
    @DisplayName("long postfix n++ (load-op-store, dup2) yields the old value")
    void longPostfixValue() throws Exception {
        // long n = 10; long m = n++; return n * 100 + m;  → n becomes 11, m = 10 → 1110
        KekropLocalVariable n = local("n", longType());
        KekropLocalVariable m = local("m", longType());
        Object result =
                run(
                        "longPostfix",
                        longType(),
                        define(n, longLiteral(10)),
                        define(m, incdec(ref(n), UnaryOperator.INCREMENT, false)),
                        returnOf(add(multiply(ref(n), longLiteral(100)), ref(m))));
        assertThat(result).isEqualTo(1110L);
    }

    // BYTECODE-FLOW-10
    @Test
    @DisplayName("double prefix ++d (load-op-store, dup2) yields the new value")
    void doublePrefixValue() throws Exception {
        // double d = 1.5; double r = ++d; return r;  → d becomes 2.5, r = 2.5
        KekropLocalVariable d = local("d", doubleType());
        KekropLocalVariable r = local("r", doubleType());
        Object result =
                run(
                        "doublePrefix",
                        doubleType(),
                        define(d, doubleLiteral(1.5)),
                        define(r, incdec(ref(d), UnaryOperator.INCREMENT, true)),
                        returnOf(ref(r)));
        assertThat(result).isEqualTo(2.5);
    }

    // BYTECODE-FLOW-10
    @Test
    @DisplayName("short overflow s++ narrows (i2s): MAX_VALUE wraps to MIN_VALUE")
    void shortOverflowTruncation() throws Exception {
        // short s = 32767; s++; return s;  → wraps to -32768 (i2s narrowing)
        KekropLocalVariable s = local("s", shortType());
        Object result =
                run(
                        "shortOverflow",
                        intType(),
                        define(s, intLiteral(Short.MAX_VALUE)),
                        incdec(ref(s), UnaryOperator.INCREMENT, false),
                        returnOf(ref(s)));
        assertThat(result).isEqualTo((int) Short.MIN_VALUE);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Object run(String suffix, KekropType returnType, KekropStatement... body)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.IncDec_" + suffix;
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

    private static KekropExpression incdec(
            KekropExpression target, UnaryOperator operator, boolean prefix) {
        return new UnaryOperationExpressionBuilder()
                .withExpression(target)
                .withOperator(operator)
                .withPrefix(prefix)
                .build();
    }

    private static KekropExpression add(KekropExpression left, KekropExpression right) {
        return binary(left, BinaryOperator.PLUS, right);
    }

    private static KekropExpression multiply(KekropExpression left, KekropExpression right) {
        return binary(left, BinaryOperator.MULTIPLY, right);
    }

    private static KekropExpression compare(
            KekropExpression left, BinaryOperator operator, KekropExpression right) {
        return binary(left, operator, right);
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

    private static KekropLocalVariable local(String name, KekropType type) {
        return new KekropLocalVariableBuilder(name, type).build();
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

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropType longType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.LONG).build();
    }

    private static KekropType doubleType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.DOUBLE).build();
    }

    private static KekropType shortType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.SHORT).build();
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
