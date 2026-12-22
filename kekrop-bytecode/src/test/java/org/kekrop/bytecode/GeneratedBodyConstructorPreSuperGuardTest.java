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
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification: a stack-map-frame-needing <strong>statement placed before</strong> the
 * explicit constructor invocation fails fast at generation time, exactly like the guard already
 * placed on the invocation's own <em>arguments</em> ({@link GeneratedBodyConstructorArgumentsTest}) — closing
 * the residual case: a statement before the invocation was previously unguarded, writing
 * silently and failing only at class load with a {@code VerifyError} (BYTECODE-LOWERING-1).
 * <p>
 * <strong>Decided limit:</strong> the limit is kept <strong>permanent</strong> —
 * {@code uninitializedThis} frame typing is deliberately not implemented. The honest workaround is a
 * {@code static} helper method: a local cannot be assigned before {@code super()}/{@code this()} either, so
 * hoisting the branching value into a local ahead of the call is not an escape hatch.
 * <p>
 * Two positive controls prove the guard is not over-broad: a non-branching statement before the invocation
 * (no frame is ever requested) still lowers and executes, and a branching statement <em>after</em> the
 * invocation — the regression the guard must not break — still lowers and executes too.
 */
@DisplayName("a frame-needing statement before super()/this() fails fast")
class GeneratedBodyConstructorPreSuperGuardTest {

    // BYTECODE-CONSTRUCTORS-7
    @Test
    @DisplayName("int x = cond ? 1 : 2; ahead of super() fails fast at generation time")
    void branchingStatementBeforeSuperFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.PreSuper_branchingStatement";
        // Ctor() { int x = (1 < 2 ? 1 : 2); super(); } — the ternary's value-merge frame would have
        // to type
        // `this` as uninitializedThis over a non-empty operand stack, which the frame model does
        // not
        // describe. Before the guard this shape wrote a class that only failed at load with a
        // VerifyError.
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
                        .build();
        KekropPlainClass model = classWithConstructor(binaryName, constructor);

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(
                        "a statement placed before the explicit constructor invocation")
                .hasMessageContaining("super(...)/this(...)")
                .hasMessageContaining("uninitializedThis")
                .hasMessageContaining("static helper method");
    }

    @Test
    @DisplayName(
            "positive control: a non-branching statement before super() still lowers and executes")
    void nonBranchingStatementBeforeSuperStillLowers() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.PreSuper_nonBranchingStatement";
        // Ctor() { int x = 5; super(); } — no frame is ever requested in this body, so the guard
        // must not be
        // over-broad: it rejects a frame that is actually needed, not every statement placed before
        // super().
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
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build();
        KekropPlainClass model = classWithConstructor(binaryName, constructor);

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
    @DisplayName("a ternary AFTER super() still lowers — the pre-super block does not leak past it")
    void branchingStatementAfterSuperStillLowers() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.PreSuper_afterInvocation";
        // Ctor() { super(); int x = (1 < 2 ? 1 : 2); } — the argument-guard "released by the
        // invocation" behavior
        // that must keep working: once the explicit invocation completes, `this` is initialized and
        // a
        // later branching statement's merge frame is legal.
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .withStatement(
                                new VariableDefinitionStatementBuilder()
                                        .withLocalVariable(
                                                new KekropLocalVariableBuilder("x", intType())
                                                        .build())
                                        .withInitializer(branchingTernary())
                                        .build())
                        .build();
        KekropPlainClass model = classWithConstructor(binaryName, constructor);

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

    private static KekropPlainClass classWithConstructor(
            String binaryName, KekropConstructor constructor) {
        return new KekropPlainClassBuilder()
                .withQName(binaryName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withConstructor(constructor)
                .build();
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

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
