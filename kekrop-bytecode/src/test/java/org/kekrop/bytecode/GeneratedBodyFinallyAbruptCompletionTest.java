package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.lang.reflect.InvocationTargetException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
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
 * Regression/invariant tests for a {@code finally} block that itself <strong>cannot complete
 * normally</strong> (ends in its own {@code return}/{@code throw}, JLS §14.20.2/§14.21) — the two
 * {@code VerifyError}-class defects found and fixed in kekrop-bytecode:
 * <ol>
 *     <li>{@code emitTryFinally} unconditionally appended a {@code GOTO end} after a normal-path
 *     {@code finally} copy and an {@code aload; athrow} rethrow tail after the catch-any copy, even when
 *     the {@code finally} copy itself was terminal — emitting unreachable, frameless code (fixed in
 *     {@code 4d40f80}, gated by {@code Flow.fallsThrough(TryStatement)}/{@code finallyFallsThrough}).</li>
 *     <li>{@code emitAbruptExitThroughFinally} unconditionally ran the original exit's terminal (and kept
 *     re-processing outer crossed scopes) even when an inlined {@code finally} copy could not itself
 *     complete normally — same defect class, on the abrupt-exit-crossing path (fixed in {@code 30ea120},
 *     {@code Flow.completesAbruptly(FinallyBody)}).</li>
 * </ol>
 * Each case here
 * passes {@code BytecodeAssertions} (full frame verification, BYTECODE-OPACITY-1) and
 * is then confirmed by execution.
 */
@DisplayName(
        "a finally that cannot complete normally overrides the try/catch outcome (JLS §14.20.2/§14.21)")
class GeneratedBodyFinallyAbruptCompletionTest {

    private static final String RE = "java.lang.RuntimeException";

    @Test
    @DisplayName(
            "(1) try { return 1; } finally { return 2; } — the finally's return overrides the try's")
    void finallyReturnOverridesTryReturn() throws Exception {
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(intLiteral(1))))
                        .withFinallyBlock(blockOf(returnOf(intLiteral(2))))
                        .build();
        assertThat(run("returnOverride", tryStmt)).isEqualTo(2);
    }

    @Test
    @DisplayName(
            "(2) try { return 1; } finally { throw new RuntimeException(\"x\"); } — the finally's throw overrides the try's return")
    void finallyThrowOverridesTryReturn() throws Exception {
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(intLiteral(1))))
                        .withFinallyBlock(blockOf(throwNew(RE, "x")))
                        .build();
        byte[] bytes = write("throwOverride", tryStmt);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryNameFor("throwOverride"), bytes);

        Throwable thrown = catchThrowable(() -> loaded.getDeclaredMethod("run").invoke(null));

        assertThat(thrown).isInstanceOf(InvocationTargetException.class);
        assertThat(thrown.getCause()).isInstanceOf(RuntimeException.class).hasMessage("x");
    }

    @Test
    @DisplayName(
            "(3) nested crossing: try { try { return 1; } finally { return 2; } } finally { return 3; } — "
                    + "the inner finally's own return itself crosses the outer finally, so the outer return wins (javac ground truth)")
    void outerFinallyReturnWinsOverNestedInnerFinallyReturn() throws Exception {
        KekropStatement inner =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(intLiteral(1))))
                        .withFinallyBlock(blockOf(returnOf(intLiteral(2))))
                        .build();
        KekropStatement outer =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(inner))
                        .withFinallyBlock(blockOf(returnOf(intLiteral(3))))
                        .build();
        assertThat(run("nestedReturnOverride", outer)).isEqualTo(3);
    }

    @Test
    @DisplayName(
            "(4) inner finally throws, outer finally still runs (observed via a static field) before the exception propagates")
    void innerFinallyThrowStillRunsOuterFinallySideEffect() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.FinallyAbrupt_nestedThrowSideEffect";
        KekropClassField marker =
                new KekropClassFieldBuilder("marker", intType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .build();
        KekropStatement inner =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(intLiteral(1))))
                        .withFinallyBlock(blockOf(throwNew(RE, "inner")))
                        .build();
        KekropStatement outer =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(inner))
                        .withFinallyBlock(
                                blockOf(assignStaticField(binaryName, marker, intLiteral(42))))
                        .build();
        KekropPlainMethod run =
                new KekropPlainMethodBuilder("run", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(outer)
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

        Throwable thrown = catchThrowable(() -> loaded.getDeclaredMethod("run").invoke(null));

        assertThat(thrown).isInstanceOf(InvocationTargetException.class);
        assertThat(thrown.getCause()).isInstanceOf(RuntimeException.class).hasMessage("inner");
        assertThat(loaded.getDeclaredField("marker").get(null)).isEqualTo(42);
    }

    @Test
    @DisplayName(
            "(5) try/catch/finally where the finally returns: the catch runs, then the non-falling-through finally decides the outcome")
    void catchRunsThenNonFallingThroughFinallyReturns() throws Exception {
        KekropLocalVariable x = local("x");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(throwNew(RE, "caught")))
                        .withCatchClause(
                                KekropTypeList.of(complex(RE)),
                                "e",
                                blockOf(assign(x, intLiteral(2))))
                        .withFinallyBlock(blockOf(returnOf(intLiteral(99))))
                        .build();
        assertThat(run("catchFinallyReturn", define(x, intLiteral(0)), tryStmt)).isEqualTo(99);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static String binaryNameFor(String suffix) {
        return "org.kekrop.bytecode.generated.FinallyAbrupt_" + suffix;
    }

    private static Object run(String suffix, KekropStatement... body) throws Exception {
        byte[] bytes = write(suffix, body);
        BytecodeAssertions.assertValid(bytes);
        return new BytesClassLoader()
                .define(binaryNameFor(suffix), bytes)
                .getDeclaredMethod("run")
                .invoke(null);
    }

    private static byte[] write(String suffix, KekropStatement... body) {
        String binaryName = binaryNameFor(suffix);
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

    private static KekropStatement throwNew(String exceptionQName, String message) {
        KekropExpression newException =
                new NewExpressionBuilder()
                        .withType(complex(exceptionQName))
                        .withArgument(
                                new StringLiteralExpressionBuilder().withValue(message).build())
                        .build();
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
