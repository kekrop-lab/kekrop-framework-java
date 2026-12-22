package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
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
 * Specification for <strong>nested {@code try}</strong> statements (a {@code try}
 * inside another). The handlers of a {@code try} are registered after the bodies they protect, so the exception
 * table lists an inner handler before its enclosers (BYTECODE-FINALLY-3) and the JVM's first-match lookup is
 * correct. Each body passes {@code BytecodeAssertions} (full
 * verification), then loads and executes.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). Covered: an inner catch winning
 * over an equally-typed outer catch (the ordering proof), an exception falling through to the outer catch, and
 * nested {@code try}/{@code finally} on the normal path and on an exceptional path that runs the inner
 * {@code finally}, the outer catch and the outer {@code finally} in turn.
 */
@DisplayName("generated bodies with nested try execute as built")
class GeneratedBodyNestedTryTest {

    private static final String ISE = "java.lang.IllegalStateException";
    private static final String RE = "java.lang.RuntimeException";

    // BYTECODE-FINALLY-3
    @Test
    @DisplayName("inner catch wins over an equally-typed outer catch (inner-first ordering)")
    void innerCatchWinsOverOuter() throws Exception {
        // try { try { throw new RuntimeException(); } catch (RuntimeException e) { return 11; } }
        // catch (RuntimeException e) { return 22; }  → 11 (inner catches first; every path returns)
        KekropStatement inner =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(throwNew(RE)))
                        .withCatchClause(
                                KekropTypeList.of(complex(RE)),
                                "e",
                                blockOf(returnOf(intLiteral(11))))
                        .build();
        KekropStatement outer =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(inner))
                        .withCatchClause(
                                KekropTypeList.of(complex(RE)),
                                "e",
                                blockOf(returnOf(intLiteral(22))))
                        .build();
        assertThat(run("innerWins", outer)).isEqualTo(11);
    }

    @Test
    @DisplayName("an exception the inner catch does not match falls through to the outer catch")
    void exceptionFallsThroughToOuterCatch() throws Exception {
        // try { try { throw new RuntimeException(); } catch (IllegalStateException e) { return 11;
        // } }
        // catch (RuntimeException e) { return 22; }  → 22 (inner does not match; every path
        // returns)
        KekropStatement inner =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(throwNew(RE)))
                        .withCatchClause(
                                KekropTypeList.of(complex(ISE)),
                                "e",
                                blockOf(returnOf(intLiteral(11))))
                        .build();
        KekropStatement outer =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(inner))
                        .withCatchClause(
                                KekropTypeList.of(complex(RE)),
                                "e",
                                blockOf(returnOf(intLiteral(22))))
                        .build();
        assertThat(run("fallThrough", outer)).isEqualTo(22);
    }

    @Test
    @DisplayName("nested try/finally on the normal path: both finallys run, innermost first")
    void nestedFinallyNormalPath() throws Exception {
        // int r = 0; try { try { r = r + 1; } finally { r = r + 10; } } finally { r = r + 100; }
        // return r; → 111
        KekropLocalVariable r = local("r");
        KekropStatement inner =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(assign(r, add(ref(r), intLiteral(1)))))
                        .withFinallyBlock(blockOf(assign(r, add(ref(r), intLiteral(10)))))
                        .build();
        KekropStatement outer =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(inner))
                        .withFinallyBlock(blockOf(assign(r, add(ref(r), intLiteral(100)))))
                        .build();
        assertThat(run("nestedNormal", define(r, intLiteral(0)), outer, returnOf(ref(r))))
                .isEqualTo(111);
    }

    // BYTECODE-FINALLY-3
    @Test
    @DisplayName("exceptional path: inner finally, then outer catch, then outer finally all run")
    void exceptionThroughInnerFinallyToOuterCatch() throws Exception {
        // int r = 0;
        // try { try { throw new RuntimeException(); } finally { r = r + 10; } }
        // catch (RuntimeException e) { r = r + 1; } finally { r = r + 100; }
        // return r;  → inner finally 10, outer catch 1, outer finally 100 → 111
        KekropLocalVariable r = local("r");
        KekropStatement inner =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(throwNew(RE)))
                        .withFinallyBlock(blockOf(assign(r, add(ref(r), intLiteral(10)))))
                        .build();
        KekropStatement outer =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(inner))
                        .withCatchClause(
                                KekropTypeList.of(complex(RE)),
                                "e",
                                blockOf(assign(r, add(ref(r), intLiteral(1)))))
                        .withFinallyBlock(blockOf(assign(r, add(ref(r), intLiteral(100)))))
                        .build();
        assertThat(run("nestedExceptional", define(r, intLiteral(0)), outer, returnOf(ref(r))))
                .isEqualTo(111);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Object run(String suffix, KekropStatement... body) throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.NestedTry_" + suffix;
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
        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        return new BytesClassLoader()
                .define(binaryName, bytes)
                .getDeclaredMethod("run")
                .invoke(null);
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

    private static KekropExpression add(KekropExpression left, KekropExpression right) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(left)
                .withOperator(BinaryOperator.PLUS)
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
