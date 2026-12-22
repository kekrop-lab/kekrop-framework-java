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
import org.kekrop.model.ast.expression.assignment.AssignmentExpressionBuilder;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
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
import org.kekrop.model.ast.statement.break_.BreakStatementBuilder;
import org.kekrop.model.ast.statement.continue_.ContinueStatementBuilder;
import org.kekrop.model.ast.statement.for_.ForStatementBuilder;
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body with
 * a classic {@code for} loop is desugared to a test-at-top loop whose {@code continue} runs the update; it
 * passes {@code BytecodeAssertions} (full frame verification), then loads and executes with the expected
 * result.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). The for-scoped loop variable
 * appears in the loop-head and update frames but not after the loop; a simple {@link
 * org.kekrop.model.ast.expression.assignment.AssignmentExpression} update is lowered as a discarded
 * expression-statement. The {@code continue}-runs-the-update behaviour (the for-vs-while difference) is
 * exercised directly — a while-style {@code continue} target would loop forever on that case.
 */
@DisplayName("generated bodies with for loops execute as built")
class GeneratedBodyForTest {

    // BYTECODE-FLOW-3
    @Test
    @DisplayName("for (int i=0; i<5; i=i+1) sum += i; — 0+1+2+3+4")
    void forLoopSums() throws Exception {
        KekropLocalVariable sum = local("sum");
        KekropLocalVariable i = local("i");
        KekropStatement loop =
                new ForStatementBuilder()
                        .withInitialization(define(i, intLiteral(0)))
                        .withCondition(compare(ref(i), BinaryOperator.LESS, intLiteral(5)))
                        .withUpdate(assignExpr(i, add(ref(i), intLiteral(1))))
                        .withBody(block(assign(sum, add(ref(sum), ref(i)))))
                        .build();
        assertThat(run("forSum", define(sum, intLiteral(0)), loop, returnOf(ref(sum))))
                .isEqualTo(10);
    }

    // BYTECODE-FLOW-3
    @Test
    @DisplayName("for continue runs the update (i still advances) — skips i==2, terminates")
    void forContinueRunsUpdate() throws Exception {
        KekropLocalVariable sum = local("sum");
        KekropLocalVariable i = local("i");
        KekropStatement skip =
                new IfStatementBuilder()
                        .withCondition(compare(ref(i), BinaryOperator.EQUAL, intLiteral(2)))
                        .withThenStatement(new ContinueStatementBuilder().build())
                        .build();
        KekropStatement loop =
                new ForStatementBuilder()
                        .withInitialization(define(i, intLiteral(0)))
                        .withCondition(compare(ref(i), BinaryOperator.LESS, intLiteral(5)))
                        .withUpdate(assignExpr(i, add(ref(i), intLiteral(1))))
                        .withBody(block(skip, assign(sum, add(ref(sum), ref(i)))))
                        .build();
        // i runs 0..4 (continue still advances i); i==2 skipped: sum = 0+1+3+4 = 8.
        assertThat(run("forContinue", define(sum, intLiteral(0)), loop, returnOf(ref(sum))))
                .isEqualTo(8);
    }

    @Test
    @DisplayName("for break exits the loop — sum of 0..2")
    void forBreakExits() throws Exception {
        KekropLocalVariable sum = local("sum");
        KekropLocalVariable i = local("i");
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(compare(ref(i), BinaryOperator.EQUAL, intLiteral(3)))
                        .withThenStatement(new BreakStatementBuilder().build())
                        .build();
        KekropStatement loop =
                new ForStatementBuilder()
                        .withInitialization(define(i, intLiteral(0)))
                        .withCondition(compare(ref(i), BinaryOperator.LESS, intLiteral(100)))
                        .withUpdate(assignExpr(i, add(ref(i), intLiteral(1))))
                        .withBody(block(guard, assign(sum, add(ref(sum), ref(i)))))
                        .build();
        assertThat(run("forBreak", define(sum, intLiteral(0)), loop, returnOf(ref(sum))))
                .isEqualTo(3);
    }

    @Test
    @DisplayName("for with no initialization — the loop variable is defined before the loop")
    void forWithoutInitialization() throws Exception {
        KekropLocalVariable sum = local("sum");
        KekropLocalVariable i = local("i");
        KekropStatement loop =
                new ForStatementBuilder()
                        .withCondition(compare(ref(i), BinaryOperator.LESS, intLiteral(3)))
                        .withUpdate(assignExpr(i, add(ref(i), intLiteral(1))))
                        .withBody(block(assign(sum, add(ref(sum), ref(i)))))
                        .build();
        assertThat(
                        run(
                                "forNoInit",
                                define(sum, intLiteral(0)),
                                define(i, intLiteral(0)),
                                loop,
                                returnOf(ref(sum))))
                .isEqualTo(3);
    }

    // BYTECODE-FLOW-3
    @Test
    @DisplayName("for (; ; i=i+1) with a null condition needs a break to exit")
    void forWithoutCondition() throws Exception {
        KekropLocalVariable i = local("i");
        KekropStatement guard =
                new IfStatementBuilder()
                        .withCondition(compare(ref(i), BinaryOperator.EQUAL, intLiteral(3)))
                        .withThenStatement(new BreakStatementBuilder().build())
                        .build();
        KekropStatement loop =
                new ForStatementBuilder()
                        .withUpdate(assignExpr(i, add(ref(i), intLiteral(1))))
                        .withBody(block(guard))
                        .build();
        assertThat(run("forNoCond", define(i, intLiteral(0)), loop, returnOf(ref(i)))).isEqualTo(3);
    }

    // BYTECODE-FLOW-3
    @Test
    @DisplayName("for with a body-declared local — scoped out of the update/exit frames")
    void forWithBodyLocal() throws Exception {
        KekropLocalVariable sum = local("sum");
        KekropLocalVariable i = local("i");
        KekropLocalVariable x = local("x");
        KekropStatement body =
                block(define(x, add(ref(i), intLiteral(1))), assign(sum, add(ref(sum), ref(x))));
        KekropStatement loop =
                new ForStatementBuilder()
                        .withInitialization(define(i, intLiteral(0)))
                        .withCondition(compare(ref(i), BinaryOperator.LESS, intLiteral(3)))
                        .withUpdate(assignExpr(i, add(ref(i), intLiteral(1))))
                        .withBody(body)
                        .build();
        // x = i+1 each iteration: sum = 1 + 2 + 3 = 6.
        assertThat(run("forBodyLocal", define(sum, intLiteral(0)), loop, returnOf(ref(sum))))
                .isEqualTo(6);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Integer run(String suffix, KekropStatement... body) throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.For_" + suffix;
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
        Method method = new BytesClassLoader().define(binaryName, bytes).getDeclaredMethod("run");
        return (Integer) method.invoke(null);
    }

    private static KekropStatement block(KekropStatement... statements) {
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
