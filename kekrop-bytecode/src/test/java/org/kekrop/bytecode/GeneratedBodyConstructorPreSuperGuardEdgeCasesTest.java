package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.thisconstructorinvocation.ThisConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.statement.while_.WhileStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Adversarial supplement to {@link GeneratedBodyConstructorPreSuperGuardTest}.
 * The production guard is <strong>structural</strong> — a single frame-guard choke point every construct that
 * branches passes through before it binds a branch target (BYTECODE-LOWERING-1) — so these tests do not probe new
 * production code paths; they probe that the choke point is genuinely reached from every statement/expression
 * shape that can request a frame, and that the window's edges (the {@code this(...)} form, multiple
 * statements, the release point) are exactly where the spec says they are.
 */
@DisplayName("edge cases — the pre-super guard window, adversarial coverage")
class GeneratedBodyConstructorPreSuperGuardEdgeCasesTest {

    // BYTECODE-CONSTRUCTORS-7
    @Test
    @DisplayName(
            "a branching statement ahead of this(...) delegation fails fast, not just ahead of super()")
    void branchingStatementBeforeThisDelegationFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.PreSuper_beforeThisDelegation";
        // Ctor() { int x = (1 < 2 ? 1 : 2); this(9); }
        // The `this(9)` target need not actually exist for write() to attempt the lowering and
        // throw — the
        // guard fires while lowering the pre-super statement, before the invocation itself is even
        // reached.
        KekropConstructor delegating =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new VariableDefinitionStatementBuilder()
                                        .withLocalVariable(
                                                new KekropLocalVariableBuilder("x", intType())
                                                        .build())
                                        .withInitializer(branchingTernary())
                                        .build())
                        .withStatement(
                                new ThisConstructorInvocationBuilder()
                                        .withArgument(intLiteral(9))
                                        .build())
                        .build();
        KekropPlainClass model = classWithConstructors(binaryName, delegating);

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(
                        "a statement placed before the explicit constructor invocation")
                .hasMessageContaining("uninitializedThis");
    }

    @Test
    @DisplayName(
            "two non-branching statements ahead of super() both lower and execute — the window tolerates >1")
    void multipleNonBranchingStatementsBeforeSuperStillLower() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.PreSuper_multipleNonBranching";
        // Ctor() { int x = 5; int y = 6; super(); }
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new VariableDefinitionStatementBuilder()
                                        .withLocalVariable(
                                                new KekropLocalVariableBuilder("x", intType())
                                                        .build())
                                        .withInitializer(intLiteral(5))
                                        .build())
                        .withStatement(
                                new VariableDefinitionStatementBuilder()
                                        .withLocalVariable(
                                                new KekropLocalVariableBuilder("y", intType())
                                                        .build())
                                        .withInitializer(intLiteral(6))
                                        .build())
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build();
        KekropPlainClass model = classWithConstructors(binaryName, constructor);

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        assertThat(
                        new BytesClassLoader()
                                .define(binaryName, bytes)
                                .getDeclaredConstructor()
                                .newInstance())
                .isNotNull();
    }

    @Test
    @DisplayName(
            "branching both before and after super() fails fast on the pre-super one, not the post-super one")
    void branchingBeforeAndAfterSuperFailsOnThePreSuperStatement() {
        String binaryName = "org.kekrop.bytecode.generated.PreSuper_beforeAndAfter";
        // Ctor() { int x = (1 < 2 ? 1 : 2); super(); int y = (1 < 2 ? 1 : 2); }
        // If the guard were mis-scoped (e.g. released too early, or never actually opened), this
        // would either
        // not throw at all or throw for the wrong reason; a message naming the pre-super guard pins
        // it to the pre-super one.
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new VariableDefinitionStatementBuilder()
                                        .withLocalVariable(
                                                new KekropLocalVariableBuilder("x", intType())
                                                        .build())
                                        .withInitializer(branchingTernary())
                                        .build())
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .withStatement(
                                new VariableDefinitionStatementBuilder()
                                        .withLocalVariable(
                                                new KekropLocalVariableBuilder("y", intType())
                                                        .build())
                                        .withInitializer(branchingTernary())
                                        .build())
                        .build();
        KekropPlainClass model = classWithConstructors(binaryName, constructor);

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(
                        "a statement placed before the explicit constructor invocation")
                .hasMessageContaining("uninitializedThis");
    }

    @Test
    @DisplayName("a comparison (not just a ternary) as a pre-super initializer fails fast")
    void comparisonStatementBeforeSuperFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.PreSuper_comparison";
        // Ctor() { boolean b = 1 < 2; super(); } — materialising a boolean needs the same
        // value-merge frame.
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new VariableDefinitionStatementBuilder()
                                        .withLocalVariable(
                                                new KekropLocalVariableBuilder("b", booleanType())
                                                        .build())
                                        .withInitializer(
                                                new BinaryOperationExpressionBuilder()
                                                        .withLeft(intLiteral(1))
                                                        .withOperator(BinaryOperator.LESS)
                                                        .withRight(intLiteral(2))
                                                        .build())
                                        .build())
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build();
        KekropPlainClass model = classWithConstructors(binaryName, constructor);

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(
                        "a statement placed before the explicit constructor invocation")
                .hasMessageContaining("uninitializedThis");
    }

    @Test
    @DisplayName("a short-circuit && as a pre-super initializer fails fast")
    void shortCircuitStatementBeforeSuperFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.PreSuper_shortCircuit";
        // Ctor() { boolean b = (1 < 2) && (3 < 4); super(); } — the skip label carries a frame too.
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new VariableDefinitionStatementBuilder()
                                        .withLocalVariable(
                                                new KekropLocalVariableBuilder("b", booleanType())
                                                        .build())
                                        .withInitializer(
                                                new BinaryOperationExpressionBuilder()
                                                        .withLeft(
                                                                new BinaryOperationExpressionBuilder()
                                                                        .withLeft(intLiteral(1))
                                                                        .withOperator(
                                                                                BinaryOperator.LESS)
                                                                        .withRight(intLiteral(2))
                                                                        .build())
                                                        .withOperator(BinaryOperator.AND)
                                                        .withRight(
                                                                new BinaryOperationExpressionBuilder()
                                                                        .withLeft(intLiteral(3))
                                                                        .withOperator(
                                                                                BinaryOperator.LESS)
                                                                        .withRight(intLiteral(4))
                                                                        .build())
                                                        .build())
                                        .build())
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build();
        KekropPlainClass model = classWithConstructors(binaryName, constructor);

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(
                        "a statement placed before the explicit constructor invocation")
                .hasMessageContaining("uninitializedThis");
    }

    @Test
    @DisplayName(
            "a bare if-statement (structural branch, not a value merge) ahead of super() fails fast")
    void ifStatementBeforeSuperFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.PreSuper_ifStatement";
        // Ctor() { if (1 < 2) { } super(); } — no value is materialized, but the merge label at the
        // end of the
        // if still needs a stack-map frame (StatementEmitter#emitIf), which is exactly the same
        // choke point.
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new IfStatementBuilder()
                                        .withCondition(
                                                new BinaryOperationExpressionBuilder()
                                                        .withLeft(intLiteral(1))
                                                        .withOperator(BinaryOperator.LESS)
                                                        .withRight(intLiteral(2))
                                                        .build())
                                        .withThenStatement(new BlockStatementBuilder().build())
                                        .build())
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build();
        KekropPlainClass model = classWithConstructors(binaryName, constructor);

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(
                        "a statement placed before the explicit constructor invocation")
                .hasMessageContaining("uninitializedThis");
    }

    // BYTECODE-CONSTRUCTORS-7
    @Test
    @DisplayName(
            "a while loop ahead of super() fails fast — the loop head/exit frames hit the same choke point")
    void whileLoopBeforeSuperFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.PreSuper_whileLoop";
        // Ctor() { while (1 < 2) { } super(); } — the loop head is a frame target on the very first
        // iteration.
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new WhileStatementBuilder()
                                        .withCondition(
                                                new BinaryOperationExpressionBuilder()
                                                        .withLeft(intLiteral(1))
                                                        .withOperator(BinaryOperator.LESS)
                                                        .withRight(intLiteral(2))
                                                        .build())
                                        .withBody(new BlockStatementBuilder().build())
                                        .build())
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build();
        KekropPlainClass model = classWithConstructors(binaryName, constructor);

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(
                        "a statement placed before the explicit constructor invocation")
                .hasMessageContaining("uninitializedThis");
    }

    @Test
    @DisplayName(
            "a bare super() with no statement ahead of it is unaffected by the pre-super window")
    void statementLessConstructorStillLowers() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.PreSuper_statementLess";
        // Ctor() { super(); } — the pre-super window opens and closes on a body with zero
        // statements ahead of
        // the invocation, i.e. it is never actually entered; this is the plain regression baseline.
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build();
        KekropPlainClass model = classWithConstructors(binaryName, constructor);

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        assertThat(
                        new BytesClassLoader()
                                .define(binaryName, bytes)
                                .getDeclaredConstructor()
                                .newInstance())
                .isNotNull();
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static KekropPlainClass classWithConstructors(
            String binaryName, KekropConstructor... constructors) {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC);
        for (KekropConstructor constructor : constructors) {
            builder.withConstructor(constructor);
        }
        return builder.build();
    }

    /** {@code 1 < 2 ? 1 : 2} — the smallest expression that needs a value-merge stack-map frame. */
    private static KekropExpression branchingTernary() {
        return new ConditionalExpressionBuilder()
                .withCondition(
                        new BinaryOperationExpressionBuilder()
                                .withLeft(intLiteral(1))
                                .withOperator(BinaryOperator.LESS)
                                .withRight(intLiteral(2))
                                .build())
                .withTrueExpression(intLiteral(1))
                .withFalseExpression(intLiteral(2))
                .build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropType booleanType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BOOLEAN).build();
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
