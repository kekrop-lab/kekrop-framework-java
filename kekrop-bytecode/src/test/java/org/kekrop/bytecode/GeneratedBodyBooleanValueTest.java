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
import org.kekrop.model.ast.expression.conditional.ConditionalExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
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
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a boolean used as a
 * <em>value</em> (a comparison or {@code &&}/{@code ||}) and a ternary {@code ?:} are materialised through a
 * branch joining at a value-merge stack-map frame the builder generates (BYTECODE-FLOW-4); {@code &&}/{@code
 * ||}/{@code !} also drive a short-circuiting condition. Each generated body passes
 * {@code BytecodeAssertions} (full frame verification), then loads and executes with the expected result.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). Boolean values are produced at statement-level positions
 * (a {@code return}, a definition initializer), where the operand stack is otherwise empty.
 */
@DisplayName("boolean-as-value, &&/||/!, and the ternary execute as built")
class GeneratedBodyBooleanValueTest {

    // BYTECODE-FLOW-4
    @Test
    @DisplayName("return i < 5; — a comparison materialised as a boolean value (1/0)")
    void comparisonAsValue() throws Exception {
        assertThat(runBool("cmpTrue", 3)).isEqualTo(true);
        assertThat(runBool("cmpFalse", 8)).isEqualTo(false);
    }

    /** {@code int i = seed; return i < 5;} */
    private static Boolean runBool(String suffix, int seed) throws Exception {
        KekropLocalVariable i = local("i");
        KekropExpression value = binary(ref(i), BinaryOperator.LESS, intLiteral(5));
        return (Boolean) run(suffix, booleanType(), define(i, intLiteral(seed)), returnOf(value));
    }

    // BYTECODE-FLOW-4
    @Test
    @DisplayName("return (i > 0) && (i < 10); — short-circuit && as a value")
    void andAsValue() throws Exception {
        assertThat(evalRange("andIn", 5)).isEqualTo(true);
        assertThat(evalRange("andLow", -1)).isEqualTo(false);
        assertThat(evalRange("andHigh", 20)).isEqualTo(false);
    }

    /** {@code int i = seed; return i > 0 && i < 10;} */
    private static Boolean evalRange(String suffix, int seed) throws Exception {
        KekropLocalVariable i = local("i");
        KekropExpression value =
                binary(
                        binary(ref(i), BinaryOperator.GREATER, intLiteral(0)),
                        BinaryOperator.AND,
                        binary(ref(i), BinaryOperator.LESS, intLiteral(10)));
        return (Boolean) run(suffix, booleanType(), define(i, intLiteral(seed)), returnOf(value));
    }

    // BYTECODE-FLOW-4
    @Test
    @DisplayName("return (i < 0) || (i > 100); — short-circuit || as a value")
    void orAsValue() throws Exception {
        assertThat(evalOutside("orLow", -5)).isEqualTo(true);
        assertThat(evalOutside("orHigh", 200)).isEqualTo(true);
        assertThat(evalOutside("orInside", 50)).isEqualTo(false);
    }

    /** {@code int i = seed; return i < 0 || i > 100;} */
    private static Boolean evalOutside(String suffix, int seed) throws Exception {
        KekropLocalVariable i = local("i");
        KekropExpression value =
                binary(
                        binary(ref(i), BinaryOperator.LESS, intLiteral(0)),
                        BinaryOperator.OR,
                        binary(ref(i), BinaryOperator.GREATER, intLiteral(100)));
        return (Boolean) run(suffix, booleanType(), define(i, intLiteral(seed)), returnOf(value));
    }

    // BYTECODE-FLOW-4
    @Test
    @DisplayName("if (a && b) — && short-circuits in condition context (no value materialised)")
    void andAsCondition() throws Exception {
        // int i = seed; if (i > 0 && i < 10) return 1; return 0;
        assertThat(condRange("condIn", 5)).isEqualTo(1);
        assertThat(condRange("condLow", -2)).isEqualTo(0);
        assertThat(condRange("condHigh", 50)).isEqualTo(0);
    }

    private static Integer condRange(String suffix, int seed) throws Exception {
        KekropLocalVariable i = local("i");
        KekropExpression cond =
                binary(
                        binary(ref(i), BinaryOperator.GREATER, intLiteral(0)),
                        BinaryOperator.AND,
                        binary(ref(i), BinaryOperator.LESS, intLiteral(10)));
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(cond)
                        .withThenStatement(returnOf(intLiteral(1)))
                        .build();
        return (Integer)
                run(suffix, intType(), define(i, intLiteral(seed)), guard, returnOf(intLiteral(0)));
    }

    // BYTECODE-FLOW-4
    @Test
    @DisplayName("if (!(i < 0)) — a ! condition flips the branch direction")
    void notAsCondition() throws Exception {
        // int i = seed; if (!(i < 0)) return 1; return 0;
        assertThat(condNotNegative("notPos", 5)).isEqualTo(1);
        assertThat(condNotNegative("notNeg", -5)).isEqualTo(0);
    }

    private static Integer condNotNegative(String suffix, int seed) throws Exception {
        KekropLocalVariable i = local("i");
        KekropExpression cond =
                new UnaryOperationExpressionBuilder()
                        .withOperator(UnaryOperator.NOT)
                        .withExpression(binary(ref(i), BinaryOperator.LESS, intLiteral(0)))
                        .build();
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(cond)
                        .withThenStatement(returnOf(intLiteral(1)))
                        .build();
        return (Integer)
                run(suffix, intType(), define(i, intLiteral(seed)), guard, returnOf(intLiteral(0)));
    }

    // BYTECODE-FLOW-4
    @Test
    @DisplayName("return i < 0 ? -1 : 1; — an int ternary value-merge")
    void intTernary() throws Exception {
        assertThat(signTernary("ternNeg", -7)).isEqualTo(-1);
        assertThat(signTernary("ternPos", 7)).isEqualTo(1);
    }

    private static Integer signTernary(String suffix, int seed) throws Exception {
        KekropLocalVariable i = local("i");
        KekropExpression ternary =
                new ConditionalExpressionBuilder()
                        .withCondition(binary(ref(i), BinaryOperator.LESS, intLiteral(0)))
                        .withTrueExpression(intLiteral(-1))
                        .withFalseExpression(intLiteral(1))
                        .build();
        return (Integer) run(suffix, intType(), define(i, intLiteral(seed)), returnOf(ternary));
    }

    // BYTECODE-FLOW-4
    @Test
    @DisplayName("return cond ? \"yes\" : \"no\"; — a reference ternary value-merge (same type)")
    void referenceTernary() throws Exception {
        KekropLocalVariable i = local("i");
        KekropExpression ternary =
                new ConditionalExpressionBuilder()
                        .withCondition(binary(ref(i), BinaryOperator.GREATER, intLiteral(0)))
                        .withTrueExpression(stringLiteral("yes"))
                        .withFalseExpression(stringLiteral("no"))
                        .build();
        Object positive =
                run("ternStrPos", stringType(), define(i, intLiteral(1)), returnOf(ternary));
        assertThat(positive).isEqualTo("yes");

        KekropLocalVariable j = local("i");
        KekropExpression ternary2 =
                new ConditionalExpressionBuilder()
                        .withCondition(binary(ref(j), BinaryOperator.GREATER, intLiteral(0)))
                        .withTrueExpression(stringLiteral("yes"))
                        .withFalseExpression(stringLiteral("no"))
                        .build();
        Object negative =
                run("ternStrNeg", stringType(), define(j, intLiteral(-1)), returnOf(ternary2));
        assertThat(negative).isEqualTo("no");
    }

    @Test
    @DisplayName("boolean flag = i == 0; return flag; — a comparison stored into a boolean local")
    void comparisonStoredInLocal() throws Exception {
        KekropLocalVariable i = local("i");
        KekropLocalVariable flag = new KekropLocalVariableBuilder("flag", booleanType()).build();
        KekropExpression cmp = binary(ref(i), BinaryOperator.EQUAL, intLiteral(0));
        Object isZero =
                run(
                        "flagZero",
                        booleanType(),
                        define(i, intLiteral(0)),
                        define(flag, cmp),
                        returnOf(ref(flag)));
        assertThat(isZero).isEqualTo(true);
    }

    // BYTECODE-FLOW-4
    @Test
    @DisplayName(
            "return cond ? \"yes\" : null; — two different reference types fail fast, no least upper bound")
    void ternaryOverDifferentReferenceTypesFailsFast() {
        KekropLocalVariable i = local("i");
        KekropExpression ternary =
                new ConditionalExpressionBuilder()
                        .withCondition(binary(ref(i), BinaryOperator.GREATER, intLiteral(0)))
                        .withTrueExpression(stringLiteral("yes"))
                        .withFalseExpression(new NullExpressionBuilder().build())
                        .build();

        assertThatThrownBy(() ->
                        run(
                                "ternMixedRefs",
                                stringType(),
                                define(i, intLiteral(1)),
                                returnOf(ternary)))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("two different reference types");
    }

    // BYTECODE-FLOW-4
    @Test
    @DisplayName("a ternary as the right operand sits under the left operand and is rejected")
    void ternaryNestedUnderAnOperandIsRejected() {
        KekropLocalVariable i = local("i");
        KekropExpression ternary =
                new ConditionalExpressionBuilder()
                        .withCondition(binary(ref(i), BinaryOperator.LESS, intLiteral(5)))
                        .withTrueExpression(intLiteral(10))
                        .withFalseExpression(intLiteral(20))
                        .build();
        KekropExpression sum = binary(intLiteral(1), BinaryOperator.PLUS, ternary);

        assertThatThrownBy(
                        () -> run("nestTern", intType(), define(i, intLiteral(3)), returnOf(sum)))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("ternary ?:")
                .hasMessageContaining("nested under other operands");
    }

    // BYTECODE-FLOW-4
    @Test
    @DisplayName(
            "a comparison used as a value in the right operand is rejected, as the left one is not")
    void comparisonValueNestedUnderAnOperandIsRejected() {
        KekropLocalVariable i = local("i");
        KekropExpression equalTruth =
                binary(
                        binary(ref(i), BinaryOperator.LESS, intLiteral(5)),
                        BinaryOperator.EQUAL,
                        binary(ref(i), BinaryOperator.GREATER, intLiteral(0)));

        assertThatThrownBy(() ->
                        run(
                                "nestCmp",
                                booleanType(),
                                define(i, intLiteral(3)),
                                returnOf(equalTruth)))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("used as a value")
                .hasMessageContaining("nested under other operands");
    }

    // BYTECODE-FLOW-4
    @Test
    @DisplayName("a ternary as the first operand has nothing beneath it and is lowered")
    void ternaryAsTheFirstOperandIsLowered() throws Exception {
        KekropLocalVariable i = local("i");
        KekropExpression ternary =
                new ConditionalExpressionBuilder()
                        .withCondition(binary(ref(i), BinaryOperator.LESS, intLiteral(5)))
                        .withTrueExpression(intLiteral(10))
                        .withFalseExpression(intLiteral(20))
                        .build();
        KekropExpression sum = binary(ternary, BinaryOperator.PLUS, intLiteral(1));

        assertThat(run("firstTern", intType(), define(i, intLiteral(3)), returnOf(sum)))
                .isEqualTo(11);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Object run(String suffix, KekropType returnType, KekropStatement... body)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Bool_" + suffix;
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

    private static KekropLocalVariable local(String name) {
        return new KekropLocalVariableBuilder(name, intType()).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression stringLiteral(String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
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

    private static KekropType stringType() {
        return new KekropComplexTypeBuilder().withQName("java.lang.String").build();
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
