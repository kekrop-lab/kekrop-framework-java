package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.enum_.EnumLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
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
import org.kekrop.model.ast.statement.break_.BreakStatementBuilder;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.switch_.SwitchStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a {@code switch} on a
 * {@code String} or an {@code enum} is lowered to a <strong>comparison chain</strong> (the user-approved
 * decision; no {@code $SwitchMap}) — an enum case compares by reference ({@code getstatic <enum>.<const>} +
 * {@code IF_ACMPEQ}), a String case by value ({@code String.equals} + {@code IFNE}) — while the case-body
 * layout, C-style fall-through, multi-label cases, {@code default} and {@code break} reuse the machinery.
 * It passes {@code BytecodeAssertions} (full frame verification), then loads and executes with the expected
 * result.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). The enum fixture switches over
 * the JDK enum {@code java.time.DayOfWeek} (loadable at test runtime); the selector is stashed in a synthetic
 * local and compared once per case.
 */
@DisplayName("generated bodies with String/enum switch execute as built")
class GeneratedBodySwitchOnObjectTest {

    private static final String DAY_OF_WEEK = "java.time.DayOfWeek";

    // BYTECODE-FLOW-7
    @Test
    @DisplayName("enum switch: each case matches by reference, with default")
    void enumMatch() throws Exception {
        assertThat(enumMatch("MONDAY")).isEqualTo(1);
        assertThat(enumMatch("FRIDAY")).isEqualTo(5);
        assertThat(enumMatch("WEDNESDAY")).isEqualTo(-1);
    }

    /** {@code DayOfWeek d = DayOfWeek.<seed>; switch (d) { case MONDAY: return 1; case FRIDAY: return 5; default: return -1; }} */
    private static int enumMatch(String seed) throws Exception {
        KekropComplexType day = complex(DAY_OF_WEEK);
        KekropLocalVariable d = local("d", day);
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(d))
                        .withCase(
                                enumLabels(day, "MONDAY"),
                                statements(returnOf(intLiteral(1))),
                                false)
                        .withCase(
                                enumLabels(day, "FRIDAY"),
                                statements(returnOf(intLiteral(5))),
                                false)
                        .withCase(
                                KekropExpressionList.of(),
                                statements(returnOf(intLiteral(-1))),
                                true)
                        .build();
        return (Integer) run("enumMatch_" + seed, intType(), define(d, enumLiteral(day, seed)), sw);
    }

    // BYTECODE-FLOW-7
    @Test
    @DisplayName("enum switch fall-through: MONDAY falls into TUESDAY; TUESDAY breaks")
    void enumFallThrough() throws Exception {
        // Models an enum switch where MONDAY falls through into TUESDAY, TUESDAY breaks, and the
        // default branch adds 100; the result is the accumulated counter starting from zero.
        assertThat(enumFall("MONDAY")).isEqualTo(11);
        assertThat(enumFall("TUESDAY")).isEqualTo(10);
        assertThat(enumFall("SUNDAY")).isEqualTo(100);
    }

    private static int enumFall(String seed) throws Exception {
        KekropComplexType day = complex(DAY_OF_WEEK);
        KekropLocalVariable d = local("d", day);
        KekropLocalVariable x = local("x", intType());
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(d))
                        .withCase(enumLabels(day, "MONDAY"), statements(addAssign(x, 1)), false)
                        .withCase(
                                enumLabels(day, "TUESDAY"),
                                statements(addAssign(x, 10), breakStatement()),
                                false)
                        .withCase(KekropExpressionList.of(), statements(addAssign(x, 100)), true)
                        .build();
        return (Integer)
                run(
                        "enumFall_" + seed,
                        intType(),
                        define(d, enumLiteral(day, seed)),
                        define(x, intLiteral(0)),
                        sw,
                        returnOf(ref(x)));
    }

    // BYTECODE-FLOW-7
    @Test
    @DisplayName("enum multi-label case SATURDAY,SUNDAY and no default falls past the switch")
    void enumMultiLabelNoDefault() throws Exception {
        // int x = 0; switch (d) { case SATURDAY, SUNDAY: x = 7; } return x;
        assertThat(enumMulti("SATURDAY")).isEqualTo(7);
        assertThat(enumMulti("SUNDAY")).isEqualTo(7);
        assertThat(enumMulti("MONDAY")).isEqualTo(0);
    }

    private static int enumMulti(String seed) throws Exception {
        KekropComplexType day = complex(DAY_OF_WEEK);
        KekropLocalVariable d = local("d", day);
        KekropLocalVariable x = local("x", intType());
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(d))
                        .withCase(
                                enumLabels(day, "SATURDAY", "SUNDAY"),
                                statements(assign(x, intLiteral(7))),
                                false)
                        .build();
        return (Integer)
                run(
                        "enumMulti_" + seed,
                        intType(),
                        define(d, enumLiteral(day, seed)),
                        define(x, intLiteral(0)),
                        sw,
                        returnOf(ref(x)));
    }

    // BYTECODE-FLOW-7
    @Test
    @DisplayName("String switch: each case matches by equals, with default")
    void stringMatch() throws Exception {
        assertThat(stringMatch("yes")).isEqualTo(1);
        assertThat(stringMatch("no")).isEqualTo(0);
        assertThat(stringMatch("maybe")).isEqualTo(-1);
    }

    /** {@code String s = "<seed>"; switch (s) { case "yes": return 1; case "no": return 0; default: return -1; }} */
    private static int stringMatch(String seed) throws Exception {
        KekropComplexType string = complex("java.lang.String");
        KekropLocalVariable s = local("s", string);
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(s))
                        .withCase(stringLabels("yes"), statements(returnOf(intLiteral(1))), false)
                        .withCase(stringLabels("no"), statements(returnOf(intLiteral(0))), false)
                        .withCase(
                                KekropExpressionList.of(),
                                statements(returnOf(intLiteral(-1))),
                                true)
                        .build();
        return (Integer) run("stringMatch_" + seed, intType(), define(s, stringLiteral(seed)), sw);
    }

    // BYTECODE-FLOW-7
    @Test
    @DisplayName("String switch fall-through: \"a\" falls into \"b\"; \"b\" breaks")
    void stringFallThrough() throws Exception {
        // Models a string switch where "a" falls through into "b", "b" breaks, and the default
        // branch adds 100; the result is the accumulated counter starting from zero.
        assertThat(stringFall("a")).isEqualTo(11);
        assertThat(stringFall("b")).isEqualTo(10);
        assertThat(stringFall("z")).isEqualTo(100);
    }

    private static int stringFall(String seed) throws Exception {
        KekropComplexType string = complex("java.lang.String");
        KekropLocalVariable s = local("s", string);
        KekropLocalVariable x = local("x", intType());
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(s))
                        .withCase(stringLabels("a"), statements(addAssign(x, 1)), false)
                        .withCase(
                                stringLabels("b"),
                                statements(addAssign(x, 10), breakStatement()),
                                false)
                        .withCase(KekropExpressionList.of(), statements(addAssign(x, 100)), true)
                        .build();
        return (Integer)
                run(
                        "stringFall_" + seed,
                        intType(),
                        define(s, stringLiteral(seed)),
                        define(x, intLiteral(0)),
                        sw,
                        returnOf(ref(x)));
    }

    // BYTECODE-FLOW-7
    @Test
    @DisplayName("String multi-label case \"x\",\"y\" and no default falls past the switch")
    void stringMultiLabelNoDefault() throws Exception {
        // int x = 0; switch (s) { case "x", "y": r = 9; } return r;
        assertThat(stringMulti("x")).isEqualTo(9);
        assertThat(stringMulti("y")).isEqualTo(9);
        assertThat(stringMulti("q")).isEqualTo(0);
    }

    private static int stringMulti(String seed) throws Exception {
        KekropComplexType string = complex("java.lang.String");
        KekropLocalVariable s = local("s", string);
        KekropLocalVariable r = local("r", intType());
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(s))
                        .withCase(
                                stringLabels("x", "y"), statements(assign(r, intLiteral(9))), false)
                        .build();
        return (Integer)
                run(
                        "stringMulti_" + seed,
                        intType(),
                        define(s, stringLiteral(seed)),
                        define(r, intLiteral(0)),
                        sw,
                        returnOf(ref(r)));
    }

    // Pins BYTECODE-FLOW-7
    @Test
    @DisplayName("null String selector throws NullPointerException (via equals), matching Java")
    void nullStringSelectorThrowsNullPointerException() {
        KekropLocalVariable s = local("s", complex("java.lang.String"));
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(s))
                        .withCase(stringLabels("yes"), statements(returnOf(intLiteral(1))), false)
                        .withCase(
                                KekropExpressionList.of(),
                                statements(returnOf(intLiteral(-1))),
                                true)
                        .build();

        assertThatThrownBy(() ->
                        run(
                                "nullString",
                                intType(),
                                define(s, new NullExpressionBuilder().build()),
                                sw))
                .isInstanceOf(InvocationTargetException.class)
                .hasCauseInstanceOf(NullPointerException.class);
    }

    // Pins BYTECODE-FLOW-7
    @Test
    @DisplayName("null enum selector falls to default (accepted deviation from Java, which throws)")
    void nullEnumSelectorTakesDefault() throws Exception {
        KekropComplexType day = complex(DAY_OF_WEEK);
        KekropLocalVariable d = local("d", day);
        KekropStatement sw =
                new SwitchStatementBuilder()
                        .withSelector(ref(d))
                        .withCase(
                                enumLabels(day, "MONDAY"),
                                statements(returnOf(intLiteral(1))),
                                false)
                        .withCase(
                                KekropExpressionList.of(),
                                statements(returnOf(intLiteral(-1))),
                                true)
                        .build();

        assertThat(run("nullEnum", intType(), define(d, new NullExpressionBuilder().build()), sw))
                .isEqualTo(-1);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static Object run(String suffix, KekropType returnType, KekropStatement... body)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.SwitchObj_" + suffix;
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

    private static KekropExpressionList enumLabels(
            KekropComplexType enumType, String... constants) {
        KekropExpression[] expressions = new KekropExpression[constants.length];
        for (int i = 0; i < constants.length; i++) {
            expressions[i] = enumLiteral(enumType, constants[i]);
        }
        return KekropExpressionList.of(expressions);
    }

    private static KekropExpressionList stringLabels(String... values) {
        KekropExpression[] expressions = new KekropExpression[values.length];
        for (int i = 0; i < values.length; i++) {
            expressions[i] = stringLiteral(values[i]);
        }
        return KekropExpressionList.of(expressions);
    }

    private static KekropStatementList statements(KekropStatement... statements) {
        return KekropStatementList.of(statements);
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

    private static KekropStatement breakStatement() {
        return new BreakStatementBuilder().build();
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

    private static KekropLocalVariable local(String name, KekropType type) {
        return new KekropLocalVariableBuilder(name, type).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression stringLiteral(String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression enumLiteral(KekropComplexType enumType, String constant) {
        return new EnumLiteralExpressionBuilder()
                .withEnumType(enumType)
                .withEnumConstantName(constant)
                .build();
    }

    private static KekropComplexType complex(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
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
