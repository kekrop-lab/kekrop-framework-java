package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.LookupSwitchInstruction;
import java.lang.classfile.instruction.TableSwitchInstruction;
import java.lang.reflect.Method;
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
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.float_.FloatLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.newarr.NewArrayExpressionBuilder;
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
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.switch_.SwitchStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: an {@code int}
 * {@code switch} is lowered to a {@code tableswitch} (dense keys) or {@code lookupswitch} (sparse) with
 * C-style fall-through and {@code break}; it passes {@code BytecodeAssertions} (full frame verification),
 * then loads and executes with the expected result.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). Covered: dense and sparse
 * dispatch, multi-label cases, an absent default, fall-through, and the loop/switch interaction where a
 * {@code break} exits the switch while a {@code continue} targets the enclosing loop.
 */
@DisplayName("generated bodies with int switch execute as built")
class GeneratedBodySwitchTest {

    // BYTECODE-FLOW-5, BYTECODE-FLOW-6
    // Pins BYTECODE-LOWERING-9
    @Test
    @DisplayName("dense keys 0/1/2 → tableswitch, with default")
    void denseTableSwitch() throws Exception {
        assertThat(dispatch("table", 0)).isEqualTo(10);
        assertThat(dispatch("table", 1)).isEqualTo(11);
        assertThat(dispatch("table", 2)).isEqualTo(12);
        assertThat(dispatch("table", 7)).isEqualTo(99);
    }

    /** {@code int i = seed; switch (i) { case 0: return 10; case 1: return 11; case 2: return 12; default: return 99; }} */
    // `suffix` is intentionally unreferenced: kept for call-site symmetry across the dispatch
    // fixtures, the generated class name is keyed on `seed`.
    private static int dispatch(@SuppressWarnings("unused") String suffix, int seed)
            throws Exception {
        KekropLocalVariable i = local("i");
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(i))
                        .withCase(labels(0), statements(returnOf(intLiteral(10))), false)
                        .withCase(labels(1), statements(returnOf(intLiteral(11))), false)
                        .withCase(labels(2), statements(returnOf(intLiteral(12))), false)
                        .withCase(
                                KekropExpressionList.of(),
                                statements(returnOf(intLiteral(99))),
                                true)
                        .build();
        return (Integer) run("table_" + seed, intType(), define(i, intLiteral(seed)), sw);
    }

    // BYTECODE-FLOW-5
    @Test
    @DisplayName("sparse keys 1/100/1000 → lookupswitch, with default")
    void sparseLookupSwitch() throws Exception {
        assertThat(sparse(1)).isEqualTo(1);
        assertThat(sparse(100)).isEqualTo(2);
        assertThat(sparse(1000)).isEqualTo(3);
        assertThat(sparse(5)).isEqualTo(-1);
    }

    private static int sparse(int seed) throws Exception {
        KekropLocalVariable i = local("i");
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(i))
                        .withCase(labels(1), statements(returnOf(intLiteral(1))), false)
                        .withCase(labels(100), statements(returnOf(intLiteral(2))), false)
                        .withCase(labels(1000), statements(returnOf(intLiteral(3))), false)
                        .withCase(
                                KekropExpressionList.of(),
                                statements(returnOf(intLiteral(-1))),
                                true)
                        .build();
        return (Integer) run("lookup_" + seed, intType(), define(i, intLiteral(seed)), sw);
    }

    // BYTECODE-FLOW-5
    @Test
    @DisplayName("fall-through: case 0 falls into case 1; case 1 breaks")
    void fallThrough() throws Exception {
        // Models an int switch where case 0 falls through into case 1, case 1 breaks, and the
        // default branch adds 100; the result is the accumulated counter starting from zero.
        assertThat(fall(0)).isEqualTo(11);
        assertThat(fall(1)).isEqualTo(10);
        assertThat(fall(9)).isEqualTo(100);
    }

    private static int fall(int seed) throws Exception {
        KekropLocalVariable i = local("i");
        KekropLocalVariable x = local("x");
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(i))
                        .withCase(labels(0), statements(addAssign(x, 1)), false)
                        .withCase(labels(1), statements(addAssign(x, 10), breakStatement()), false)
                        .withCase(KekropExpressionList.of(), statements(addAssign(x, 100)), true)
                        .build();
        return (Integer)
                run(
                        "fall_" + seed,
                        intType(),
                        define(i, intLiteral(seed)),
                        define(x, intLiteral(0)),
                        sw,
                        returnOf(ref(x)));
    }

    // BYTECODE-FLOW-5, BYTECODE-FLOW-6
    @Test
    @DisplayName("multi-label case 1,2 and no default falls past the switch")
    void multiLabelNoDefault() throws Exception {
        // int i = seed; int x = 0; switch (i) { case 1, 2: x = 12; } return x;
        assertThat(multi(1)).isEqualTo(12);
        assertThat(multi(2)).isEqualTo(12);
        assertThat(multi(3)).isEqualTo(0);
    }

    private static int multi(int seed) throws Exception {
        KekropLocalVariable i = local("i");
        KekropLocalVariable x = local("x");
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(i))
                        .withCase(labels(1, 2), statements(assign(x, intLiteral(12))), false)
                        .build();
        return (Integer)
                run(
                        "multi_" + seed,
                        intType(),
                        define(i, intLiteral(seed)),
                        define(x, intLiteral(0)),
                        sw,
                        returnOf(ref(x)));
    }

    // BYTECODE-FLOW-6
    @Test
    @DisplayName("switch inside a loop: break exits the switch, continue targets the loop")
    void switchInsideLoop() throws Exception {
        // Models a counting loop from 0 to 4 whose inner switch skips the sum for the value 2 via
        // continue and leaves the switch by break otherwise; the result is the running sum.
        KekropLocalVariable sum = local("sum");
        KekropLocalVariable i = local("i");
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(i))
                        .withCase(labels(2), statements(continueStatement()), false)
                        .withCase(KekropExpressionList.of(), statements(breakStatement()), true)
                        .build();
        KekropStatement loopBody = blockOf(sw, assign(sum, add(ref(sum), ref(i))));
        KekropStatement loop =
                new ForStatementBuilder()
                        .withInitialization(define(i, intLiteral(0)))
                        .withCondition(compare(ref(i), BinaryOperator.LESS, intLiteral(5)))
                        .withUpdate(assignExpr(i, add(ref(i), intLiteral(1))))
                        .withBody(loopBody)
                        .build();
        // i==2 continues the for (sum += 2 skipped): sum = 0 + 1 + 3 + 4 = 8.
        assertThat(run("inLoop", intType(), define(sum, intLiteral(0)), loop, returnOf(ref(sum))))
                .isEqualTo(8);
    }

    // BYTECODE-FLOW-5
    @Test
    @DisplayName(
            "dense keys emit a TABLESWITCH instruction, sparse keys a LOOKUPSWITCH instruction")
    void denseKeysEmitTableswitchAndSparseKeysEmitLookupswitch() {
        assertThat(switchInstructionKinds(switchBytes("dense", 0, 1, 2)))
                .containsExactly("TABLESWITCH");
        assertThat(switchInstructionKinds(switchBytes("sparse", 1, 100, 1000)))
                .containsExactly("LOOKUPSWITCH");
    }

    // BYTECODE-FLOW-5, BYTECODE-FLOW-7
    @Test
    @DisplayName("switch (long) — a selector that is not int-category fails fast")
    void longSelectorFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.SwitchOpcode_longSelector";
        KekropLocalVariable selector =
                new KekropLocalVariableBuilder(
                                "l",
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.LONG).build())
                        .build();
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(selector))
                        .withCase(labels(1), statements(returnOf(intLiteral(1))), false)
                        .withCase(
                                KekropExpressionList.of(),
                                statements(returnOf(intLiteral(-1))),
                                true)
                        .build();
        KekropPlainClass model =
                classWithRun(
                        binaryName,
                        define(selector, new LongLiteralExpressionBuilder().withValue(1L).build()),
                        sw);

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class);
    }

    // Pins BYTECODE-FLOW-7
    @Test
    @DisplayName(
            "switch (float), switch (double) and switch (int[]) — selectors that are not int-category fail fast")
    void floatDoubleAndArraySelectorsFailFast() {
        KekropType intArray = new KekropArrayTypeBuilder().withType(intType()).build();

        assertSelectorFailsFast(
                "floatSelector",
                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.FLOAT).build(),
                new FloatLiteralExpressionBuilder().withValue(1.0f).build());
        assertSelectorFailsFast(
                "doubleSelector",
                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.DOUBLE).build(),
                new DoubleLiteralExpressionBuilder().withValue(1.0d).build());
        assertSelectorFailsFast(
                "arraySelector",
                intArray,
                new NewArrayExpressionBuilder()
                        .withType(intType())
                        .withDimension(intLiteral(1))
                        .build());
    }

    private static void assertSelectorFailsFast(
            String suffix, KekropType selectorType, KekropExpression initial) {
        KekropLocalVariable selector = new KekropLocalVariableBuilder("sel", selectorType).build();
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(selector))
                        .withCase(labels(1), statements(returnOf(intLiteral(1))), false)
                        .withCase(
                                KekropExpressionList.of(),
                                statements(returnOf(intLiteral(-1))),
                                true)
                        .build();
        KekropPlainClass model =
                classWithRun(
                        "org.kekrop.bytecode.generated.SwitchOpcode_" + suffix,
                        define(selector, initial),
                        sw);

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .as(suffix)
                .isInstanceOf(BytecodeException.class);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /** {@code int i = 0; switch (i) { case k: return k; ... default: return -1; }} written to bytes (not loaded). */
    private static byte[] switchBytes(String suffix, int... keys) {
        KekropLocalVariable i = local("i");
        SwitchStatementBuilder builder = new SwitchStatementBuilder().withSelector(ref(i));
        for (int key : keys) {
            builder.withCase(labels(key), statements(returnOf(intLiteral(key))), false);
        }
        builder.withCase(KekropExpressionList.of(), statements(returnOf(intLiteral(-1))), true);
        byte[] bytes =
                new BytecodeMapper()
                        .write(
                                classWithRun(
                                        "org.kekrop.bytecode.generated.SwitchOpcode_" + suffix,
                                        define(i, intLiteral(0)),
                                        builder.build()));
        BytecodeAssertions.assertValid(bytes);
        return bytes;
    }

    private static KekropPlainClass classWithRun(String binaryName, KekropStatement... body) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder("run", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC);
        for (KekropStatement statement : body) {
            builder.withStatement(statement);
        }
        return new KekropPlainClassBuilder()
                .withQName(binaryName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withMethod(builder.build())
                .build();
    }

    /** The switch instructions (TABLESWITCH / LOOKUPSWITCH) found in the generated {@code run} method. */
    private static List<String> switchInstructionKinds(byte[] bytes) {
        MethodModel run =
                ClassFile.of().parse(bytes).methods().stream()
                        .filter(method -> "run".equals(method.methodName().stringValue()))
                        .findFirst()
                        .orElseThrow(
                                () -> new AssertionError("no method 'run' in the generated class"));
        return run.code().orElseThrow().elementList().stream()
                .filter(instruction ->
                        instruction instanceof TableSwitchInstruction
                                || instruction instanceof LookupSwitchInstruction)
                .map(instruction ->
                        instruction instanceof TableSwitchInstruction
                                ? "TABLESWITCH"
                                : "LOOKUPSWITCH")
                .toList();
    }

    private static Object run(String suffix, KekropType returnType, KekropStatement... body)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Switch_" + suffix;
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

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Method method = new BytesClassLoader().define(binaryName, bytes).getDeclaredMethod("run");
        return method.invoke(null);
    }

    private static KekropExpressionList labels(int... keys) {
        KekropExpression[] expressions = new KekropExpression[keys.length];
        for (int i = 0; i < keys.length; i++) {
            expressions[i] = intLiteral(keys[i]);
        }
        return KekropExpressionList.of(expressions);
    }

    private static KekropStatementList statements(KekropStatement... statements) {
        return KekropStatementList.of(statements);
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

    private static KekropExpression assignExpr(KekropLocalVariable local, KekropExpression value) {
        return new AssignmentExpressionBuilder()
                .withLeftHandSide(ref(local))
                .withExpression(value)
                .build();
    }

    private static KekropStatement breakStatement() {
        return new BreakStatementBuilder().build();
    }

    private static KekropStatement continueStatement() {
        return new ContinueStatementBuilder().build();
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
