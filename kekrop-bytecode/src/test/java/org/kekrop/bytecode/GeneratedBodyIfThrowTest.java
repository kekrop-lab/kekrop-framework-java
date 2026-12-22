package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body
 * with {@code if}/{@code if-else}, comparisons in condition context, and {@code throw} is lowered to the
 * branch machinery (blocks, labels and conditional jumps of the {@code CodeBuilder}), whose stack-map frames at
 * every branch target the Class-File API generates (BYTECODE-LOWERING-2), passes
 * {@code BytecodeAssertions} (which performs full data-flow verification of those frames), then loads and
 * executes with the expected behaviour.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8): comparisons lower directly to the negated branch
 * ({@code IF_ICMP*}/{@code IFNULL}/{@code IFNONNULL}/{@code IF_ACMP*}), a boolean value to {@code IFEQ}, and a
 * {@code throw} to {@code ATHROW}. The frame describes the method's base locals only ({@code this} +
 * parameters); no body-declared local crosses a merge in these scenarios.
 */
@DisplayName("generated bodies with if/throw and comparisons execute as built")
class GeneratedBodyIfThrowTest {

    // BYTECODE-FLOW-1
    @Test
    @DisplayName("if (a == b) — IF_ICMPNE (false branch)")
    void intEqual() throws Exception {
        assertThat(compareInts(BinaryOperator.EQUAL, 4, 4)).isEqualTo(1);
        assertThat(compareInts(BinaryOperator.EQUAL, 4, 5)).isEqualTo(0);
    }

    @Test
    @DisplayName("if (a != b) — IF_ICMPEQ")
    void intNotEqual() throws Exception {
        assertThat(compareInts(BinaryOperator.NOT_EQUAL, 4, 5)).isEqualTo(1);
        assertThat(compareInts(BinaryOperator.NOT_EQUAL, 4, 4)).isEqualTo(0);
    }

    // BYTECODE-FLOW-1
    @Test
    @DisplayName("if (a < b) — IF_ICMPGE")
    void intLess() throws Exception {
        assertThat(compareInts(BinaryOperator.LESS, 3, 5)).isEqualTo(1);
        assertThat(compareInts(BinaryOperator.LESS, 5, 3)).isEqualTo(0);
        assertThat(compareInts(BinaryOperator.LESS, 5, 5)).isEqualTo(0);
    }

    @Test
    @DisplayName("if (a <= b) — IF_ICMPGT")
    void intLessEqual() throws Exception {
        assertThat(compareInts(BinaryOperator.LESS_EQUAL, 5, 5)).isEqualTo(1);
        assertThat(compareInts(BinaryOperator.LESS_EQUAL, 6, 5)).isEqualTo(0);
    }

    @Test
    @DisplayName("if (a > b) — IF_ICMPLE")
    void intGreater() throws Exception {
        assertThat(compareInts(BinaryOperator.GREATER, 6, 5)).isEqualTo(1);
        assertThat(compareInts(BinaryOperator.GREATER, 5, 5)).isEqualTo(0);
    }

    @Test
    @DisplayName("if (a >= b) — IF_ICMPLT")
    void intGreaterEqual() throws Exception {
        assertThat(compareInts(BinaryOperator.GREATER_EQUAL, 5, 5)).isEqualTo(1);
        assertThat(compareInts(BinaryOperator.GREATER_EQUAL, 4, 5)).isEqualTo(0);
    }

    @Test
    @DisplayName("if (x < 10) return 1; else return 2; — both branches terminal, no merge frame")
    void ifElseBothReturn() throws Exception {
        KekropStatement thenReturn = returnOf(intLiteral(1));
        KekropStatement elseReturn = returnOf(intLiteral(2));
        assertThat(runIfElse(3, thenReturn, elseReturn)).isEqualTo(1);
        assertThat(runIfElse(30, thenReturn, elseReturn)).isEqualTo(2);
    }

    // BYTECODE-FLOW-1
    @Test
    @DisplayName(
            "if (x < 0) throw new IllegalArgumentException(); return x; — ATHROW on the taken branch")
    void throwsWhenNegative() throws Exception {
        Method negative = guardMethod("guardNeg", -5);
        assertThatThrownBy(() -> negative.invoke(null))
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(IllegalArgumentException.class);

        Method positive = guardMethod("guardPos", 7);
        assertThat(positive.invoke(null)).isEqualTo(7);
    }

    // BYTECODE-FLOW-1
    @Test
    @DisplayName("if (s == null) — IFNONNULL; if (s != null) — IFNULL")
    void referenceNullComparison() throws Exception {
        assertThat(runNullCheck("eqNull", BinaryOperator.EQUAL, null)).isEqualTo(1);
        assertThat(runNullCheck("eqNonNull", BinaryOperator.EQUAL, "x")).isEqualTo(0);
        assertThat(runNullCheck("neNonNull", BinaryOperator.NOT_EQUAL, "x")).isEqualTo(1);
        assertThat(runNullCheck("neNull", BinaryOperator.NOT_EQUAL, null)).isEqualTo(0);
    }

    // BYTECODE-FLOW-1
    @Test
    @DisplayName("if (a == b) for two references — IF_ACMPNE")
    void referenceEquality() throws Exception {
        // Two equal String literals are interned to the same reference, so a == b is true.
        KekropLocalVariable a = local("a", stringType());
        KekropLocalVariable b = local("b", stringType());
        KekropStatement defineA = define(a, stringLiteral("same"));
        KekropStatement defineB = define(b, stringLiteral("same"));
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(binary(reference(a), BinaryOperator.EQUAL, reference(b)))
                        .withThenStatement(returnOf(intLiteral(1)))
                        .build();
        Method method =
                loadStaticMethod(
                        "acmpEq", intType(), defineA, defineB, guard, returnOf(intLiteral(0)));
        assertThat(method.invoke(null)).isEqualTo(1);
    }

    // Pins BYTECODE-FLOW-12
    @Test
    @DisplayName("if (a < b) for two references fails fast — references admit only == and !=")
    void referenceOrderingComparisonFailsFast() {
        KekropLocalVariable a = local("a", stringType());
        KekropLocalVariable b = local("b", stringType());
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(binary(reference(a), BinaryOperator.LESS, reference(b)))
                        .withThenStatement(returnOf(intLiteral(1)))
                        .build();

        assertThatThrownBy(() ->
                        loadStaticMethod(
                                "acmpLess",
                                intType(),
                                define(a, stringLiteral("x")),
                                define(b, stringLiteral("y")),
                                guard,
                                returnOf(intLiteral(0))))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("supports only == and !=");
    }

    // BYTECODE-FLOW-1
    @Test
    @DisplayName("if (b) — a boolean value lowers to IFEQ")
    void booleanAsCondition() throws Exception {
        assertThat(runBooleanGuard("boolTrue", true)).isEqualTo(1);
        assertThat(runBooleanGuard("boolFalse", false)).isEqualTo(0);
    }

    @Test
    @DisplayName("instance method: this is carried in the stack-map frame at the merge")
    void instanceMethodFrameCarriesThis() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.IfThrow_instance";
        KekropLocalVariable x = local("x", intType());
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(binary(reference(x), BinaryOperator.LESS, intLiteral(3)))
                        .withThenStatement(returnOf(intLiteral(0)))
                        .build();
        KekropPlainMethod method =
                new KekropPlainMethodBuilder("compute", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(define(x, intLiteral(5)))
                        .withStatement(guard)
                        .withStatement(returnOf(intLiteral(9)))
                        .build();
        KekropConstructor defaultConstructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withConstructor(defaultConstructor)
                        .withMethod(method)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        assertThat(loaded.getDeclaredMethod("compute").invoke(instance)).isEqualTo(9);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /** {@code if (a OP b) return 1; return 0;} as a static int method, executed. */
    private static Integer compareInts(BinaryOperator operator, int a, int b) throws Exception {
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(binary(intLiteral(a), operator, intLiteral(b)))
                        .withThenStatement(returnOf(intLiteral(1)))
                        .build();
        String suffix = "cmp_" + operator.name() + "_" + a + "_" + b;
        return (Integer)
                loadStaticMethod(suffix, intType(), guard, returnOf(intLiteral(0))).invoke(null);
    }

    /** {@code int x = value; if (x < 10) <then> else <else>} as a static int method, executed. */
    private static Integer runIfElse(int value, KekropStatement thenStmt, KekropStatement elseStmt)
            throws Exception {
        KekropLocalVariable x = local("x", intType());
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(binary(reference(x), BinaryOperator.LESS, intLiteral(10)))
                        .withThenStatement(thenStmt)
                        .withElseStatement(elseStmt)
                        .build();
        Method method =
                loadStaticMethod("ifElse_" + value, intType(), define(x, intLiteral(value)), guard);
        return (Integer) method.invoke(null);
    }

    /** {@code int x = value; if (x < 0) throw new IllegalArgumentException(); return x;} static int method. */
    private static Method guardMethod(String suffix, int value) throws Exception {
        KekropLocalVariable x = local("x", intType());
        KekropExpression newException =
                new NewExpressionBuilder()
                        .withType(complex("java.lang.IllegalArgumentException"))
                        .build();
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(binary(reference(x), BinaryOperator.LESS, intLiteral(0)))
                        .withThenStatement(
                                new ThrowStatementBuilder().withExpression(newException).build())
                        .build();
        return loadStaticMethod(
                suffix, intType(), define(x, intLiteral(value)), guard, returnOf(reference(x)));
    }

    /** {@code String s = value; if (s OP null) return 1; return 0;} as a static int method, executed. */
    private static Integer runNullCheck(String suffix, BinaryOperator operator, String value)
            throws Exception {
        KekropLocalVariable s = local("s", stringType());
        KekropExpression initializer = value == null ? nullLiteral() : stringLiteral(value);
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(binary(reference(s), operator, nullLiteral()))
                        .withThenStatement(returnOf(intLiteral(1)))
                        .build();
        Method method =
                loadStaticMethod(
                        suffix, intType(), define(s, initializer), guard, returnOf(intLiteral(0)));
        return (Integer) method.invoke(null);
    }

    /** {@code boolean b = value; if (b) return 1; return 0;} as a static int method, executed. */
    private static Integer runBooleanGuard(String suffix, boolean value) throws Exception {
        KekropLocalVariable b = local("b", booleanType());
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(reference(b))
                        .withThenStatement(returnOf(intLiteral(1)))
                        .build();
        Method method =
                loadStaticMethod(
                        suffix,
                        intType(),
                        define(b, new BooleanLiteralExpressionBuilder().withValue(value).build()),
                        guard,
                        returnOf(intLiteral(0)));
        return (Integer) method.invoke(null);
    }

    private static Method loadStaticMethod(
            String suffix, KekropType returnType, KekropStatement... body) throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.IfThrow_" + suffix;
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
        return new BytesClassLoader().define(binaryName, bytes).getDeclaredMethod("run");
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

    private static KekropExpression reference(KekropLocalVariable local) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(local).build();
    }

    private static KekropLocalVariable local(String name, KekropType type) {
        return new KekropLocalVariableBuilder(name, type).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression stringLiteral(String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression nullLiteral() {
        return new NullExpressionBuilder().build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropComplexType complex(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropType booleanType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BOOLEAN).build();
    }

    private static KekropType stringType() {
        return complex("java.lang.String");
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
