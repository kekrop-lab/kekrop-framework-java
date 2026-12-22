package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.assignment.AssignmentExpressionBuilder;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReferenceBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.break_.BreakStatementBuilder;
import org.kekrop.model.ast.statement.continue_.ContinueStatementBuilder;
import org.kekrop.model.ast.statement.for_.ForStatementBuilder;
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.try_.TryStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification for the write-side body back-end: a single abrupt exit
 * ({@code return}/{@code break}/{@code continue}) that crosses <strong>one</strong> {@code finally} runs that
 * {@code finally} before exiting — the {@code finally} is inlined at the exit site and carved out of the
 * exception table by a post-hoc gap. Each generated body passes {@code BytecodeAssertions} (full frame
 * verification) and then executes with the expected behaviour (the oracle is execution, BYTECODE-OPACITY-8).
 * <p>
 * An exit that crosses <strong>two or more</strong> nested finallies (multi-cross) is covered in
 * {@code GeneratedBodyNestedFinallyCrossingTest}.
 */
@DisplayName("a single abrupt exit through a finally runs it, then exits")
class GeneratedBodyAbruptExitFinallyTest {

    private static final String RE = "java.lang.RuntimeException";

    // BYTECODE-FINALLY-4
    @Test
    @DisplayName("return <value> through a finally: the finally runs, the value is returned")
    void returnValueThroughFinally() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.AbruptFinally_returnValue";
        KekropClassField marker = intField("marker");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(intLiteral(7))))
                        .withFinallyBlock(
                                blockOf(assignStaticField(binaryName, marker, intLiteral(9))))
                        .build();
        Class<?> loaded =
                load(
                        binaryName,
                        classWith(binaryName, returnType(intType()), List.of(marker), tryStmt));
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(7);
        assertThat(loaded.getDeclaredField("marker").get(null)).isEqualTo(9);
    }

    // BYTECODE-FINALLY-4
    @Test
    @DisplayName("bare return; through a finally: the finally runs before the void exit")
    void voidReturnThroughFinally() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.AbruptFinally_voidReturn";
        KekropClassField marker = intField("marker");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(new ReturnStatementBuilder().build()))
                        .withFinallyBlock(
                                blockOf(assignStaticField(binaryName, marker, intLiteral(5))))
                        .build();
        Class<?> loaded =
                load(
                        binaryName,
                        classWith(binaryName, returnType(voidType()), List.of(marker), tryStmt));
        loaded.getDeclaredMethod("run").invoke(null);
        assertThat(loaded.getDeclaredField("marker").get(null)).isEqualTo(5);
    }

    // BYTECODE-FINALLY-4
    @Test
    @DisplayName("the returned value is stashed before the finally runs (finally cannot change it)")
    void returnedValueStashedBeforeFinally() throws Exception {
        // int run() { int x = 1; try { return x; } finally { x = 99; } } must return 1, not 99 (JLS
        // §14.20.2):
        // the value is captured at the return, before the finally mutates the local.
        String binaryName = "org.kekrop.bytecode.generated.AbruptFinally_stash";
        KekropLocalVariable x = local("x");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(ref(x))))
                        .withFinallyBlock(blockOf(assign(x, intLiteral(99))))
                        .build();
        Class<?> loaded =
                load(
                        binaryName,
                        classWith(
                                binaryName,
                                returnType(intType()),
                                List.of(),
                                define(x, intLiteral(1)),
                                tryStmt));
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(1);
    }

    // BYTECODE-FINALLY-4
    @Test
    @DisplayName("break through a finally: the finally runs once, then the loop is left")
    void breakThroughFinally() throws Exception {
        // int run() { int x=0; for (i=0;i<3;i++) { try { break; } finally { x += 10; } } return x;
        // } → 10
        String binaryName = "org.kekrop.bytecode.generated.AbruptFinally_break";
        KekropLocalVariable x = local("x");
        KekropLocalVariable i = local("i");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(new BreakStatementBuilder().build()))
                        .withFinallyBlock(blockOf(addAssign(x, 10)))
                        .build();
        KekropStatement loop = forLoop(i, tryStmt);
        Class<?> loaded =
                load(
                        binaryName,
                        classWith(
                                binaryName,
                                returnType(intType()),
                                List.of(),
                                define(x, intLiteral(0)),
                                loop,
                                returnOf(ref(x))));
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(10);
    }

    // BYTECODE-FINALLY-4
    @Test
    @DisplayName("continue through a finally: the finally runs on every iteration")
    void continueThroughFinally() throws Exception {
        // int run() { int x=0; for (i=0;i<3;i++) { try { continue; } finally { x += 10; } } return
        // x; } → 30
        String binaryName = "org.kekrop.bytecode.generated.AbruptFinally_continue";
        KekropLocalVariable x = local("x");
        KekropLocalVariable i = local("i");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(new ContinueStatementBuilder().build()))
                        .withFinallyBlock(blockOf(addAssign(x, 10)))
                        .build();
        KekropStatement loop = forLoop(i, tryStmt);
        Class<?> loaded =
                load(
                        binaryName,
                        classWith(
                                binaryName,
                                returnType(intType()),
                                List.of(),
                                define(x, intLiteral(0)),
                                loop,
                                returnOf(ref(x))));
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(30);
    }

    // BYTECODE-FINALLY-4
    @Test
    @DisplayName(
            "return through a finally with a catch present: the finally is carved out of every range")
    void returnThroughFinallyWithCatch() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.AbruptFinally_withCatch";
        KekropClassField marker = intField("marker");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(intLiteral(7))))
                        .withCatchClause(
                                typeList(complex(RE)), "e", blockOf(returnOf(intLiteral(2))))
                        .withFinallyBlock(
                                blockOf(assignStaticField(binaryName, marker, intLiteral(9))))
                        .build();
        Class<?> loaded =
                load(
                        binaryName,
                        classWith(binaryName, returnType(intType()), List.of(marker), tryStmt));
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(7);
        assertThat(loaded.getDeclaredField("marker").get(null)).isEqualTo(9);
    }

    // BYTECODE-FINALLY-4
    @Test
    @DisplayName(
            "two returns in one try body → two gaps, both carved out, both paths run the finally")
    void twoReturnsTwoGaps() throws Exception {
        // int run() { try { if (input > 0) return 1; return 2; } finally { marker = 9; } }
        String binaryName = "org.kekrop.bytecode.generated.AbruptFinally_twoGaps";
        KekropClassField input = intField("input");
        KekropClassField marker = intField("marker");
        KekropStatement guarded =
                new IfStatementBuilder()
                        .withCondition(
                                compare(
                                        staticFieldRead(binaryName, input),
                                        BinaryOperator.GREATER,
                                        intLiteral(0)))
                        .withThenStatement(blockOf(returnOf(intLiteral(1))))
                        .build();
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(guarded, returnOf(intLiteral(2))))
                        .withFinallyBlock(
                                blockOf(assignStaticField(binaryName, marker, intLiteral(9))))
                        .build();
        Class<?> loaded =
                load(
                        binaryName,
                        classWith(
                                binaryName,
                                returnType(intType()),
                                List.of(input, marker),
                                tryStmt));

        loaded.getDeclaredField("input").set(null, 5);
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(1);
        assertThat(loaded.getDeclaredField("marker").get(null)).isEqualTo(9);

        loaded.getDeclaredField("input").set(null, -1);
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(2);
    }

    @Test
    @DisplayName("an exit crossing two empty finallies runs")
    void multiLevelCrossingRuns() throws Exception {
        // try { try { return 1; } finally {} } finally {} — both (empty) finallies are crossed;
        // every split
        // sub-range collapses to zero width and is dropped, leaving a valid class. Returns 1. (The
        // observable
        // ordering of non-empty nested finallies is asserted in
        // GeneratedBodyNestedFinallyCrossingTest.)
        String binaryName = "org.kekrop.bytecode.generated.AbruptFinally_multiLevel";
        KekropStatement inner =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(intLiteral(1))))
                        .withFinallyBlock(blockOf())
                        .build();
        KekropStatement outer =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(inner))
                        .withFinallyBlock(blockOf())
                        .build();
        Class<?> loaded =
                load(binaryName, classWith(binaryName, returnType(intType()), List.of(), outer));
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(1);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Class<?> load(String binaryName, KekropPlainClass model) {
        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        return new BytesClassLoader().define(binaryName, bytes);
    }

    private static KekropPlainClass classWith(
            String binaryName,
            KekropReturnType rt,
            List<KekropClassField> fields,
            KekropStatement... body) {
        KekropPlainMethodBuilder method =
                new KekropPlainMethodBuilder("run", rt)
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC);
        for (KekropStatement statement : body) {
            method.withStatement(statement);
        }
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(method.build());
        for (KekropClassField field : fields) {
            builder.withField(field);
        }
        return builder.build();
    }

    private static KekropStatement forLoop(KekropLocalVariable i, KekropStatement body) {
        return new ForStatementBuilder()
                .withInitialization(define(i, intLiteral(0)))
                .withCondition(compare(ref(i), BinaryOperator.LESS, intLiteral(3)))
                .withUpdate(assignExpr(i, add(ref(i), intLiteral(1))))
                .withBody(blockOf(body))
                .build();
    }

    private static KekropClassField intField(String name) {
        return new KekropClassFieldBuilder(name, intType())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .build();
    }

    private static KekropStatement blockOf(KekropStatement... statements) {
        BlockStatementBuilder builder = new BlockStatementBuilder();
        for (KekropStatement statement : statements) {
            builder.withStatement(statement);
        }
        return builder.build();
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

    private static KekropStatement addAssign(KekropLocalVariable local, int delta) {
        return assign(local, add(ref(local), intLiteral(delta)));
    }

    private static KekropStatement assignStaticField(
            String binaryName, KekropClassField field, KekropExpression value) {
        return new VariableAssignmentStatementBuilder()
                .withTarget(staticFieldRead(binaryName, field))
                .withValue(value)
                .build();
    }

    private static KekropExpression staticFieldRead(String binaryName, KekropClassField field) {
        return new FieldAccessorExpressionBuilder()
                .withTarget(new StaticClassReferenceBuilder().withType(complex(binaryName)).build())
                .withField(field)
                .build();
    }

    private static KekropExpression assignExpr(KekropLocalVariable local, KekropExpression value) {
        return new AssignmentExpressionBuilder()
                .withLeftHandSide(ref(local))
                .withExpression(value)
                .build();
    }

    private static KekropExpression add(KekropExpression left, KekropExpression right) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(left)
                .withOperator(BinaryOperator.PLUS)
                .withRight(right)
                .build();
    }

    private static KekropExpression compare(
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

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropComplexType complex(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static org.kekrop.model.ast.type.list.KekropTypeList<KekropType> typeList(
            KekropType type) {
        return org.kekrop.model.ast.type.list.KekropTypeList.of(type);
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropType voidType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();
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
