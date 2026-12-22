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
import org.kekrop.model.ast.expression.assignment.AssignmentExpressionBuilder;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReferenceBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.break_.BreakStatementBuilder;
import org.kekrop.model.ast.statement.for_.ForStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder;
import org.kekrop.model.ast.statement.try_.TryStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.list.KekropTypeList;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a {@code try}/
 * {@code finally} (and {@code try}/{@code catch}/{@code finally}) lowers by finally duplication — the
 * {@code finally} runs on the normal-completion path, after a catch, and on the exceptional path (a
 * synthetic catch-any that rethrows). It passes {@code BytecodeAssertions} (full frame verification), then
 * loads and executes with the expected behaviour.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). A single abrupt exit
 * ({@code return}/{@code break}/{@code continue}) that crosses the {@code finally} runs it first;
 * those two cases are asserted by execution here, and exhaustively in {@code GeneratedBodyAbruptExitFinallyTest}.
 */
@DisplayName("generated bodies with try/finally execute as built")
class GeneratedBodyTryFinallyTest {

    private static final String ISE = "java.lang.IllegalStateException";
    private static final String RE = "java.lang.RuntimeException";

    // BYTECODE-FINALLY-1
    @Test
    @DisplayName("finally runs on normal completion of the try")
    void finallyOnNormalCompletion() throws Exception {
        KekropLocalVariable x = local("x");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(assign(x, intLiteral(1))))
                        .withFinallyBlock(blockOf(addAssign(x, 10)))
                        .build();
        assertThat(run("normal", define(x, intLiteral(0)), tryStmt, returnOf(ref(x))))
                .isEqualTo(11);
    }

    // BYTECODE-FINALLY-1
    @Test
    @DisplayName("finally runs after a catch handles the exception")
    void finallyAfterCatch() throws Exception {
        KekropLocalVariable x = local("x");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(throwNew(ISE)))
                        .withCatchClause(
                                KekropTypeList.of(complex(ISE)),
                                "e",
                                blockOf(assign(x, intLiteral(2))))
                        .withFinallyBlock(blockOf(addAssign(x, 10)))
                        .build();
        // try throws → caught (x=2) → finally (x=12).
        assertThat(run("afterCatch", define(x, intLiteral(0)), tryStmt, returnOf(ref(x))))
                .isEqualTo(12);
    }

    // BYTECODE-FINALLY-1
    @Test
    @DisplayName("finally runs (try falls through) even when the catch is not entered")
    void finallyWithUnusedCatch() throws Exception {
        KekropLocalVariable x = local("x");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(assign(x, intLiteral(1))))
                        .withCatchClause(
                                KekropTypeList.of(complex(RE)),
                                "e",
                                blockOf(assign(x, intLiteral(2))))
                        .withFinallyBlock(blockOf(addAssign(x, 10)))
                        .build();
        assertThat(run("unusedCatch", define(x, intLiteral(0)), tryStmt, returnOf(ref(x))))
                .isEqualTo(11);
    }

    // BYTECODE-FINALLY-1
    @Test
    @DisplayName(
            "finally runs on the exceptional path before the exception propagates (catch-any rethrow)")
    void finallyOnExceptionalPath() throws Exception {
        // static int marker; static void run() { try { throw new ISE(); } finally { marker = 7; } }
        // Invoking run() throws ISE (the catch-any rethrows), but the finally ran first — observed
        // via the
        // static field that survives the propagation.
        String binaryName = "org.kekrop.bytecode.generated.Finally_exceptional";
        KekropClassField marker =
                new KekropClassFieldBuilder("marker", intType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .build();
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(throwNew(ISE)))
                        .withFinallyBlock(
                                blockOf(assignStaticField(binaryName, marker, intLiteral(7))))
                        .build();
        KekropPlainMethod run =
                new KekropPlainMethodBuilder("run", new KekropReturnTypeBuilder(voidType()).build())
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(tryStmt)
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withField(marker)
                        .withMethod(run)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        assertThatThrownBy(() -> loaded.getDeclaredMethod("run").invoke(null))
                .isInstanceOf(java.lang.reflect.InvocationTargetException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
        assertThat(loaded.getDeclaredField("marker").get(null)).isEqualTo(7);
    }

    @Test
    @DisplayName("a return that crosses the finally runs it, then returns")
    void returnCrossingFinallyRunsIt() throws Exception {
        // A return crossing a finally is the single-cross abrupt exit: the return crosses the
        // finally (which sets x — unobservable here), and returns its stashed value 1.
        KekropLocalVariable x = local("x");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(intLiteral(1))))
                        .withFinallyBlock(blockOf(assign(x, intLiteral(5))))
                        .build();
        assertThat(run("retCross", define(x, intLiteral(0)), tryStmt)).isEqualTo(1);
    }

    @Test
    @DisplayName("a break that exits a try/finally runs it, then leaves the loop")
    void breakCrossingFinallyRunsIt() throws Exception {
        // The break crosses the finally (x = 5) before leaving the loop, so run() returns 5.
        KekropLocalVariable x = local("x");
        KekropLocalVariable i = local("i");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(new BreakStatementBuilder().build()))
                        .withFinallyBlock(blockOf(assign(x, intLiteral(5))))
                        .build();
        KekropStatement loop =
                new ForStatementBuilder()
                        .withInitialization(define(i, intLiteral(0)))
                        .withCondition(compare(ref(i), BinaryOperator.LESS, intLiteral(3)))
                        .withUpdate(assignExpr(i, add(ref(i), intLiteral(1))))
                        .withBody(blockOf(tryStmt))
                        .build();
        assertThat(run("breakCross", define(x, intLiteral(0)), loop, returnOf(ref(x))))
                .isEqualTo(5);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Object run(String suffix, KekropStatement... body) throws Exception {
        byte[] bytes = write(suffix, body);
        BytecodeAssertions.assertValid(bytes);
        String binaryName = "org.kekrop.bytecode.generated.Finally_" + suffix;
        return new BytesClassLoader()
                .define(binaryName, bytes)
                .getDeclaredMethod("run")
                .invoke(null);
    }

    private static byte[] write(String suffix, KekropStatement... body) {
        String binaryName = "org.kekrop.bytecode.generated.Finally_" + suffix;
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder("run", returnType(intType()))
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
        return new BytecodeMapper().write(model);
    }

    private static KekropStatement blockOf(KekropStatement... statements) {
        BlockStatementBuilder builder = new BlockStatementBuilder();
        for (KekropStatement statement : statements) {
            builder.withStatement(statement);
        }
        return builder.build();
    }

    private static KekropStatement throwNew(String exceptionQName) {
        KekropExpression newException =
                new NewExpressionBuilder().withType(complex(exceptionQName)).build();
        return new ThrowStatementBuilder().withExpression(newException).build();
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
        KekropExpression target =
                new FieldAccessorExpressionBuilder()
                        .withTarget(
                                new StaticClassReferenceBuilder()
                                        .withType(complex(binaryName))
                                        .build())
                        .withField(field)
                        .build();
        return new VariableAssignmentStatementBuilder().withTarget(target).withValue(value).build();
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
