package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpression;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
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
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatement;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.declaration.VariableDeclarationStatement;
import org.kekrop.model.ast.statement.variable.declaration.VariableDeclarationStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatement;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body
 * that declares local variables and stores/loads them is lowered to the {@code ?STORE}/{@code ?LOAD}
 * instructions against hand-assigned local-variable slots, passes {@code BytecodeAssertions}, then loads
 * and executes with the expected result.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). Exercised:
 * {@link VariableDefinitionStatement} (declare + initialize → store), {@link LocalVariableReferenceExpression}
 * (load), {@link VariableDeclarationStatement} + {@link VariableAssignmentStatement} (declare then store),
 * category-2 locals ({@code long} takes two slots), multiple locals (slot allocation), and the {@code this}
 * slot offset for an instance method.
 */
@DisplayName("generated bodies with local variables execute as built")
class GeneratedBodyLocalVariableTest {

    @Test
    @DisplayName("int x = 42; return x; — definition stores, reference loads (ISTORE/ILOAD)")
    void definesAndReturnsIntLocal() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Local_defineInt";
        KekropLocalVariable x = local("x", intType());
        KekropPlainMethod method =
                staticMethod(
                        binaryName,
                        "compute",
                        intType(),
                        define(x, intLiteral(42)),
                        returnOf(reference(x)));

        Method compute = buildAndLoadStatic(binaryName, "compute", method);
        assertThat(compute.invoke(null)).isEqualTo(42);
    }

    @Test
    @DisplayName(
            "long x = 9000000000L; return x; — a category-2 local takes two slots (LSTORE/LLOAD)")
    void definesAndReturnsLongLocal() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Local_defineLong";
        KekropLocalVariable x = local("x", longType());
        KekropPlainMethod method =
                staticMethod(
                        binaryName,
                        "compute",
                        longType(),
                        define(
                                x,
                                new LongLiteralExpressionBuilder()
                                        .withValue(9_000_000_000L)
                                        .build()),
                        returnOf(reference(x)));

        Method compute = buildAndLoadStatic(binaryName, "compute", method);
        assertThat(compute.invoke(null)).isEqualTo(9_000_000_000L);
    }

    @Test
    @DisplayName("int a = 10; int b = 20; return b; — two locals get distinct slots")
    void allocatesDistinctSlotsForTwoLocals() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Local_twoLocals";
        KekropLocalVariable a = local("a", intType());
        KekropLocalVariable b = local("b", intType());
        KekropPlainMethod method =
                staticMethod(
                        binaryName,
                        "compute",
                        intType(),
                        define(a, intLiteral(10)),
                        define(b, intLiteral(20)),
                        returnOf(reference(b)));

        Method compute = buildAndLoadStatic(binaryName, "compute", method);
        assertThat(compute.invoke(null)).isEqualTo(20);
    }

    @Test
    @DisplayName("int x; x = 7; return x; — bare declaration then assignment stores into the slot")
    void declaresThenAssignsLocal() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Local_declareAssign";
        KekropLocalVariable x = local("x", intType());
        KekropPlainMethod method =
                staticMethod(
                        binaryName,
                        "compute",
                        intType(),
                        new VariableDeclarationStatementBuilder().withLocalVariable(x).build(),
                        new VariableAssignmentStatementBuilder()
                                .withTarget(reference(x))
                                .withValue(intLiteral(7))
                                .build(),
                        returnOf(reference(x)));

        Method compute = buildAndLoadStatic(binaryName, "compute", method);
        assertThat(compute.invoke(null)).isEqualTo(7);
    }

    @Test
    @DisplayName(
            "instance int m() { int x = 5; return x; } — local slot is offset past the this slot")
    void localSlotIsOffsetPastThisOnInstanceMethod() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Local_instanceOffset";
        KekropLocalVariable x = local("x", intType());
        KekropPlainMethod method =
                new KekropPlainMethodBuilder("m", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(define(x, intLiteral(5)))
                        .withStatement(returnOf(reference(x)))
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
        assertThat(loaded.getDeclaredMethod("m").invoke(instance)).isEqualTo(5);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Method buildAndLoadStatic(
            String binaryName, String methodName, KekropPlainMethod method) throws Exception {
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(method)
                        .build();
        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        return loaded.getDeclaredMethod(methodName);
    }

    /** A {@code public static} method named {@code name} with the given body. */
    private static KekropPlainMethod staticMethod(
            String binaryName, String name, KekropType returnType, KekropStatement... body) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name, returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC);
        for (KekropStatement statement : body) {
            builder.withStatement(statement);
        }
        return builder.build();
    }

    private static KekropLocalVariable local(String name, KekropType type) {
        return new KekropLocalVariableBuilder(name, type).build();
    }

    private static KekropStatement define(KekropLocalVariable local, KekropExpression initializer) {
        return new VariableDefinitionStatementBuilder()
                .withLocalVariable(local)
                .withInitializer(initializer)
                .build();
    }

    private static KekropExpression reference(KekropLocalVariable local) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(local).build();
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropType longType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.LONG).build();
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
