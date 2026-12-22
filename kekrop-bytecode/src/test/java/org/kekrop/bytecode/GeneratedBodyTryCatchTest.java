package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassHierarchyResolver;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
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
 * Happy-path specification for the <strong>write-side body back-end</strong>: a {@code try}/
 * {@code catch} (including multi-catch and several clauses) lowers to an exception table with per-handler
 * frames (the thrown exception on the stack, stored into the catch parameter's slot); it passes the JDK verifier through
 * {@code BytecodeAssertions} (full frame verification), then loads and executes with the expected behaviour.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). Covered: a caught exception,
 * the no-exception fall-through path, rethrowing the caught parameter, multi-catch, clause ordering, and an
 * uncaught exception propagating past a non-matching handler. {@code finally} and try-with-resources are
 * later sub-slices.
 */
@DisplayName("generated bodies with try/catch execute as built")
class GeneratedBodyTryCatchTest {

    private static final String ISE = "java.lang.IllegalStateException";
    private static final String IAE = "java.lang.IllegalArgumentException";
    private static final String NFE = "java.lang.NumberFormatException";
    private static final String RE = "java.lang.RuntimeException";

    // BYTECODE-FLOW-9
    @Test
    @DisplayName("try throws, catch returns — the handler runs")
    void catchHandlesException() throws Exception {
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(throwNew(ISE)))
                        .withCatchClause(
                                KekropTypeList.of(complex(ISE)),
                                "e",
                                blockOf(returnOf(intLiteral(1))))
                        .build();
        assertThat(run("caught", intType(), tryStmt)).isEqualTo(1);
    }

    // BYTECODE-FLOW-9
    @Test
    @DisplayName("no exception thrown — the try block falls through past the handler")
    void noExceptionFallsThrough() throws Exception {
        KekropLocalVariable x = local("x");
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(assign(x, intLiteral(5))))
                        .withCatchClause(
                                KekropTypeList.of(complex(RE)),
                                "e",
                                blockOf(assign(x, intLiteral(-1))))
                        .build();
        assertThat(run("noExc", intType(), define(x, intLiteral(0)), tryStmt, returnOf(ref(x))))
                .isEqualTo(5);
    }

    // BYTECODE-FLOW-9
    @Test
    @DisplayName("catch rethrows the caught parameter (ASTORE then ALOAD + ATHROW)")
    void rethrowsParameter() throws Exception {
        KekropLocalVariable e = exceptionLocal("e", ISE);
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(throwNew(ISE)))
                        .withCatchClause(
                                KekropTypeList.of(complex(ISE)), "e", blockOf(throwOf(ref(e))))
                        .build();
        Method method = method("rethrow", intType(), tryStmt);
        assertThatThrownBy(() -> method.invoke(null))
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    // BYTECODE-FLOW-9
    @Test
    @DisplayName("multi-catch (A | B) shares one handler")
    void multiCatch() throws Exception {
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(throwNew(IAE)))
                        .withCatchClause(
                                KekropTypeList.of(complex(ISE), complex(IAE)),
                                "e",
                                blockOf(returnOf(intLiteral(2))))
                        .build();
        assertThat(run("multi", intType(), tryStmt)).isEqualTo(2);
    }

    // BYTECODE-FLOW-9
    @Test
    @DisplayName("several catch clauses dispatch by type, in order")
    void clauseOrder() throws Exception {
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(throwNew(IAE)))
                        .withCatchClause(
                                KekropTypeList.of(complex(NFE)),
                                "e",
                                blockOf(returnOf(intLiteral(1))))
                        .withCatchClause(
                                KekropTypeList.of(complex(IAE)),
                                "e",
                                blockOf(returnOf(intLiteral(2))))
                        .build();
        // IAE is not a NumberFormatException, so the second clause handles it.
        assertThat(run("order", intType(), tryStmt)).isEqualTo(2);
    }

    // BYTECODE-FLOW-9
    @Test
    @DisplayName("an exception not matched by any handler propagates")
    void uncaughtPropagates() throws Exception {
        KekropStatement tryStmt =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(throwNew(ISE)))
                        .withCatchClause(
                                KekropTypeList.of(complex(NFE)),
                                "e",
                                blockOf(returnOf(intLiteral(1))))
                        .build();
        Method method = method("uncaught", intType(), tryStmt);
        assertThatThrownBy(() -> method.invoke(null))
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Object run(String suffix, KekropType returnType, KekropStatement... body)
            throws Exception {
        return method(suffix, returnType, body).invoke(null);
    }

    private static Method method(String suffix, KekropType returnType, KekropStatement... body)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Try_" + suffix;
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

        // A multi-catch handler merges its caught types, which needs the class hierarchy, so the
        // options carry one.
        byte[] bytes =
                new BytecodeMapper()
                        .write(
                                model,
                                WriteOptions.defaults()
                                        .withHierarchyResolver(
                                                ClassHierarchyResolver.defaultResolver()));
        BytecodeAssertions.assertValid(bytes);
        return new BytesClassLoader().define(binaryName, bytes).getDeclaredMethod("run");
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

    private static KekropStatement throwOf(KekropExpression value) {
        return new ThrowStatementBuilder().withExpression(value).build();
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

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropExpression ref(KekropLocalVariable local) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(local).build();
    }

    private static KekropLocalVariable local(String name) {
        return new KekropLocalVariableBuilder(name, intType()).build();
    }

    private static KekropLocalVariable exceptionLocal(String name, String exceptionQName) {
        return new KekropLocalVariableBuilder(name, complex(exceptionQName)).build();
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
