package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.instanceof_.InstanceOfExpressionBuilder;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodref.MethodReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.switch_.SwitchExpressionBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.assert_.AssertStatementBuilder;
import org.kekrop.model.ast.statement.empty.EmptyStatementBuilder;
import org.kekrop.model.ast.statement.enhancedfor.EnhancedForStatementBuilder;
import org.kekrop.model.ast.statement.labeled.LabeledStatementBuilder;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.synchronized_.SynchronizedStatementBuilder;
import org.kekrop.model.ast.statement.yield_.YieldStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification for the statement and expression kinds the emitters do not lower: a generated body that
 * contains one is rejected fail-fast through the public facade as {@link BytecodeException}, never emitted
 * as silently wrong bytecode, so there are no bytes to verify with {@code BytecodeAssertions}.
 */
@DisplayName("Statement and expression kinds without a lowering fail fast through the facade")
class GeneratedBodyUnloweredKindsFailFastTest {

    // BYTECODE-LOWERING-10
    @Test
    @DisplayName("an enhanced for statement is rejected with BytecodeException")
    void enhancedForIsRejected() {
        KekropStatement statement =
                new EnhancedForStatementBuilder()
                        .withVariable(new KekropLocalVariableBuilder("item", objectType()).build())
                        .withIterable(intLiteral(0))
                        .withBody(new EmptyStatementBuilder().build())
                        .build();

        assertRejected("EnhancedFor", statement);
    }

    // BYTECODE-LOWERING-10
    @Test
    @DisplayName("a synchronized statement is rejected with BytecodeException")
    void synchronizedIsRejected() {
        KekropStatement statement =
                new SynchronizedStatementBuilder()
                        .withLock(intLiteral(0))
                        .withBody(returnOf(intLiteral(1)))
                        .build();

        assertRejected("Synchronized", statement);
    }

    // BYTECODE-LOWERING-10
    @Test
    @DisplayName("a labeled statement is rejected with BytecodeException")
    void labeledIsRejected() {
        KekropStatement statement =
                new LabeledStatementBuilder()
                        .withLabel("outer")
                        .withStatement(returnOf(intLiteral(1)))
                        .build();

        assertRejected("Labeled", statement);
    }

    // BYTECODE-LOWERING-10
    @Test
    @DisplayName("an assert statement is rejected with BytecodeException")
    void assertIsRejected() {
        KekropStatement statement =
                new AssertStatementBuilder()
                        .withCondition(
                                new BooleanLiteralExpressionBuilder().withValue(true).build())
                        .build();

        assertRejected("Assert", statement);
    }

    // BYTECODE-LOWERING-10
    @Test
    @DisplayName("a yield statement is rejected with BytecodeException")
    void yieldIsRejected() {
        KekropStatement statement =
                new YieldStatementBuilder().withExpression(intLiteral(1)).build();

        assertRejected("Yield", statement);
    }

    // BYTECODE-LOWERING-10
    @Test
    @DisplayName("an empty statement is rejected with BytecodeException")
    void emptyIsRejected() {
        KekropStatement statement = new EmptyStatementBuilder().build();

        assertRejected("Empty", statement);
    }

    // BYTECODE-LOWERING-10
    @Test
    @DisplayName("an instanceof expression is rejected with BytecodeException")
    void instanceOfIsRejected() {
        KekropExpression expression =
                new InstanceOfExpressionBuilder()
                        .withExpression(intLiteral(0))
                        .withType(objectType())
                        .build();

        assertRejected("InstanceOf", returnOf(expression));
    }

    // BYTECODE-LOWERING-10
    @Test
    @DisplayName("a switch expression is rejected with BytecodeException")
    void switchExpressionIsRejected() {
        KekropExpression expression =
                new SwitchExpressionBuilder()
                        .withSelector(intLiteral(0))
                        .withCase(
                                KekropExpressionList.of(intLiteral(0)),
                                KekropStatementList.of(
                                        new YieldStatementBuilder()
                                                .withExpression(intLiteral(1))
                                                .build()),
                                false)
                        .withCase(
                                KekropExpressionList.of(),
                                KekropStatementList.of(
                                        new YieldStatementBuilder()
                                                .withExpression(intLiteral(2))
                                                .build()),
                                true)
                        .build();

        assertRejected("SwitchExpression", returnOf(expression));
    }

    // BYTECODE-LOWERING-10
    @Test
    @DisplayName("a method reference expression is rejected with BytecodeException")
    void methodReferenceIsRejected() {
        KekropPlainMethod target =
                new KekropPlainMethodBuilder("target", returnType(intType()))
                        .withOwnClass(
                                owner("org.kekrop.bytecode.generated.UnloweredMethodRefTarget"))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .build();
        KekropExpression expression =
                new MethodReferenceExpressionBuilder()
                        .withTypeQualifier(
                                complexType(
                                        "org.kekrop.bytecode.generated.UnloweredMethodRefTarget"))
                        .withMethod(target)
                        .build();

        assertRejected("MethodReference", returnOf(expression));
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static void assertRejected(String suffix, KekropStatement statement) {
        String binaryName = "org.kekrop.bytecode.generated.Unlowered_" + suffix;
        KekropPlainMethod method =
                new KekropPlainMethodBuilder("run", returnType(objectType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(statement)
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(method)
                        .build();

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .as(suffix)
                .isInstanceOf(BytecodeException.class)
                .hasCauseInstanceOf(UnsupportedOperationException.class);
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropType objectType() {
        return complexType("java.lang.Object");
    }

    private static KekropType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }
}
