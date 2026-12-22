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
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body that
 * returns a binary <em>arithmetic</em> expression is lowered to the type-appropriate arithmetic opcode
 * ({@code IADD}/{@code ISUB}/{@code IMUL}/{@code IDIV}/{@code IREM} and the {@code L}/{@code F}/{@code D}
 * variants), passes {@code BytecodeAssertions}, then loads and returns the computed value.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). Both operands must share a
 * numeric type — the writer performs no implicit promotion (a model author inserts an explicit cast) — and
 * the opcode is keyed by that operand type. Comparison/logical operators (which branch) are a later slice.
 */
@DisplayName("generated bodies with binary arithmetic execute as built")
class GeneratedBodyArithmeticTest {

    // BYTECODE-OPERATORS-1
    @Test
    @DisplayName("return 2 + 3 — IADD")
    void addsInts() throws Exception {
        assertThat(computeInt("addInts", binary(intLiteral(2), BinaryOperator.PLUS, intLiteral(3))))
                .isEqualTo(5);
    }

    // BYTECODE-OPERATORS-1
    @Test
    @DisplayName("return 20 / 5 — IDIV")
    void dividesInts() throws Exception {
        assertThat(
                        computeInt(
                                "divInts",
                                binary(intLiteral(20), BinaryOperator.DIVIDE, intLiteral(5))))
                .isEqualTo(4);
    }

    // BYTECODE-OPERATORS-1
    @Test
    @DisplayName("return 17 % 5 — IREM")
    void remaindersInts() throws Exception {
        assertThat(
                        computeInt(
                                "remInts",
                                binary(intLiteral(17), BinaryOperator.MODULO, intLiteral(5))))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("return (2 + 3) * 4 — nested arithmetic")
    void nestedArithmetic() throws Exception {
        KekropExpression sum = binary(intLiteral(2), BinaryOperator.PLUS, intLiteral(3));
        assertThat(computeInt("nested", binary(sum, BinaryOperator.MULTIPLY, intLiteral(4))))
                .isEqualTo(20);
    }

    // BYTECODE-OPERATORS-1
    @Test
    @DisplayName("return 9000000000L + 1L — LADD over category-2 operands")
    void addsLongs() throws Exception {
        KekropExpression op =
                binary(longLiteral(9_000_000_000L), BinaryOperator.PLUS, longLiteral(1L));
        Method method = staticMethodReturning("addLongs", longType(), returnOf(op));
        assertThat(method.invoke(null)).isEqualTo(9_000_000_001L);
    }

    // BYTECODE-OPERATORS-1
    @Test
    @DisplayName("return 3.0 / 2.0 — DDIV")
    void dividesDoubles() throws Exception {
        KekropExpression op = binary(doubleLiteral(3.0), BinaryOperator.DIVIDE, doubleLiteral(2.0));
        Method method = staticMethodReturning("divDoubles", doubleType(), returnOf(op));
        assertThat(method.invoke(null)).isEqualTo(1.5);
    }

    @Test
    @DisplayName("int a = 10; return a + 5 — an operand loaded from a local")
    void addsLocalAndLiteral() throws Exception {
        KekropLocalVariable a = new KekropLocalVariableBuilder("a", intType()).build();
        KekropStatement define =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(a)
                        .withInitializer(intLiteral(10))
                        .build();
        KekropExpression sum = binary(reference(a), BinaryOperator.PLUS, intLiteral(5));
        Method method = staticMethodReturning("addLocal", intType(), define, returnOf(sum));
        assertThat(method.invoke(null)).isEqualTo(15);
    }

    // BYTECODE-OPERATORS-1
    @Test
    @DisplayName(
            "return 1 + 2L — operands of different numeric categories fail fast, there is no implicit promotion")
    void mixedNumericCategoriesFailFastWithoutImplicitPromotion() {
        KekropExpression mixed = binary(intLiteral(1), BinaryOperator.PLUS, longLiteral(2L));

        assertThatThrownBy(() -> staticMethodReturning("mixed", longType(), returnOf(mixed)))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("no implicit promotion");
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Integer computeInt(String name, KekropExpression value) throws Exception {
        return (Integer) staticMethodReturning(name, intType(), returnOf(value)).invoke(null);
    }

    private static Method staticMethodReturning(
            String name, KekropType returnType, KekropStatement... body) throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Arith_" + name;
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name, returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC);
        for (KekropStatement statement : body) {
            builder.withStatement(statement);
        }
        KekropPlainMethod method = builder.build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(method)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        return new BytesClassLoader().define(binaryName, bytes).getDeclaredMethod(name);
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

    private static KekropExpression reference(KekropLocalVariable local) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(local).build();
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
