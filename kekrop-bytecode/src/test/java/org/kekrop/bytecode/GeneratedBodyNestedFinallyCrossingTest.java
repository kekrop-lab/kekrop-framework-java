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
import org.kekrop.model.ast.statement.for_.ForStatementBuilder;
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
 * ({@code return}/{@code break}/{@code continue}) that crosses <strong>two or more</strong> nested
 * {@code finally} blocks runs them all, <strong>innermost first</strong>, before exiting. Each crossed
 * {@code finally} is inlined at the exit site in its own carved-out exception-table gap; the innermost-first
 * order makes {@code gapStart_inner < gapStart_outer}, so the inner {@code finally} copy stays protected by the
 * outer {@code try} (an exception thrown by it still runs the outer {@code finally}).
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8): the running order of the nested
 * finallies is observed through a shared counter, and the stashed return value is shown to survive every crossed
 * {@code finally}. Each body passes {@code BytecodeAssertions} (full frame verification).
 */
@DisplayName("an abrupt exit through nested finallies runs them innermost first")
class GeneratedBodyNestedFinallyCrossingTest {

    // BYTECODE-FINALLY-5
    @Test
    @DisplayName("return through two finallies runs both, innermost first, and returns the value")
    void returnThroughTwoFinallies() throws Exception {
        // int run() { try { try { return 1; } finally { o = 1; } } finally { o = o + 10; } }
        // Inner-first → o = 1 then 1 + 10 = 11 (outer-first would give 1). Return value is 1.
        String binaryName = "org.kekrop.bytecode.generated.NestedFinally_returnTwo";
        KekropClassField o = intField("o");
        KekropStatement inner =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(intLiteral(1))))
                        .withFinallyBlock(blockOf(setStatic(binaryName, o, intLiteral(1))))
                        .build();
        KekropStatement outer =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(inner))
                        .withFinallyBlock(
                                blockOf(
                                        setStatic(
                                                binaryName,
                                                o,
                                                add(staticRead(binaryName, o), intLiteral(10)))))
                        .build();
        Class<?> loaded =
                load(binaryName, classWith(binaryName, returnType(intType()), List.of(o), outer));
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(1);
        assertThat(loaded.getDeclaredField("o").get(null)).isEqualTo(11);
    }

    // BYTECODE-FINALLY-5
    @Test
    @DisplayName("return through three finallies runs all three, innermost first")
    void returnThroughThreeFinallies() throws Exception {
        // Inner-first → o = 1 → 11 → 111 (any other order yields a different value), proving
        // N-level generality.
        String binaryName = "org.kekrop.bytecode.generated.NestedFinally_returnThree";
        KekropClassField o = intField("o");
        KekropStatement inner =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(intLiteral(1))))
                        .withFinallyBlock(blockOf(setStatic(binaryName, o, intLiteral(1))))
                        .build();
        KekropStatement mid =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(inner))
                        .withFinallyBlock(
                                blockOf(
                                        setStatic(
                                                binaryName,
                                                o,
                                                add(staticRead(binaryName, o), intLiteral(10)))))
                        .build();
        KekropStatement outer =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(mid))
                        .withFinallyBlock(
                                blockOf(
                                        setStatic(
                                                binaryName,
                                                o,
                                                add(staticRead(binaryName, o), intLiteral(100)))))
                        .build();
        Class<?> loaded =
                load(binaryName, classWith(binaryName, returnType(intType()), List.of(o), outer));
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(1);
        assertThat(loaded.getDeclaredField("o").get(null)).isEqualTo(111);
    }

    // BYTECODE-FINALLY-5
    @Test
    @DisplayName("the returned value is stashed before any of the crossed finallies run")
    void returnedValueStashedThroughTwoFinallies() throws Exception {
        // int run() { int x = 1; try { try { return x; } finally { x = 50; } } finally { x = 99; }
        // } → 1
        String binaryName = "org.kekrop.bytecode.generated.NestedFinally_stash";
        KekropLocalVariable x = local("x");
        KekropStatement inner =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(returnOf(ref(x))))
                        .withFinallyBlock(blockOf(assign(x, intLiteral(50))))
                        .build();
        KekropStatement outer =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(inner))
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
                                outer));
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(1);
    }

    // BYTECODE-FINALLY-5
    @Test
    @DisplayName("break through two finallies runs both, innermost first, then leaves the loop")
    void breakThroughTwoFinallies() throws Exception {
        // int run() { int order=0; for (i=0;i<3;i++) { try { try { break; } finally { order=1; } }
        //             finally { order=order+10; } } return order; } → 11
        String binaryName = "org.kekrop.bytecode.generated.NestedFinally_break";
        KekropLocalVariable order = local("order");
        KekropLocalVariable i = local("i");
        KekropStatement inner =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(new BreakStatementBuilder().build()))
                        .withFinallyBlock(blockOf(assign(order, intLiteral(1))))
                        .build();
        KekropStatement outer =
                new TryStatementBuilder()
                        .withTryBlock(blockOf(inner))
                        .withFinallyBlock(blockOf(addAssign(order, 10)))
                        .build();
        KekropStatement loop =
                new ForStatementBuilder()
                        .withInitialization(define(i, intLiteral(0)))
                        .withCondition(compare(ref(i), BinaryOperator.LESS, intLiteral(3)))
                        .withUpdate(assignExpr(i, add(ref(i), intLiteral(1))))
                        .withBody(blockOf(outer))
                        .build();
        Class<?> loaded =
                load(
                        binaryName,
                        classWith(
                                binaryName,
                                returnType(intType()),
                                List.of(),
                                define(order, intLiteral(0)),
                                loop,
                                returnOf(ref(order))));
        assertThat(loaded.getDeclaredMethod("run").invoke(null)).isEqualTo(11);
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

    private static KekropStatement setStatic(
            String binaryName, KekropClassField field, KekropExpression value) {
        return new VariableAssignmentStatementBuilder()
                .withTarget(staticRead(binaryName, field))
                .withValue(value)
                .build();
    }

    private static KekropExpression staticRead(String binaryName, KekropClassField field) {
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
