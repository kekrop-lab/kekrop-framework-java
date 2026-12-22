package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.arrayaccess.ArrayAccessExpressionBuilder;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.newarr.NewArrayExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.operator.UnaryOperator;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReferenceBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.expression.unaryoperation.UnaryOperationExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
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
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a {@code ++}/{@code --}
 * on a <strong>field</strong> or <strong>array-element</strong> lvalue (closing the deferral). The lvalue
 * is read-modified-written, and a value-producing form weaves the result past the receiver / array+index with
 * the right {@code dup_x*}: a static field needs none ({@code dup}/{@code dup2}), an instance field
 * {@code dup_x1}/{@code dup2_x1}, an array element {@code dup_x2}/{@code dup2_x2}. Each generated body passes
 * {@code BytecodeAssertions} (full verification), then loads and executes with the expected result.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). Covered: a static field
 * (statement decrement and a postfix value), an instance field (an {@code int} postfix and a category-2
 * {@code long} prefix), and an array element (an {@code int} postfix and a category-2 {@code long} prefix).
 */
@DisplayName("generated bodies with ++/-- on a field/array lvalue execute as built")
class GeneratedBodyIncrementDecrementLvalueTest {

    // BYTECODE-FLOW-11
    @Test
    @DisplayName("static int field decrement statement: 0, S--, S-- is -2")
    void staticFieldDecrementStatement() throws Exception {
        // static int S;  S--; S--; return S;  → -2
        String binaryName = "org.kekrop.bytecode.generated.IncDecLvalue_staticDecr";
        KekropClassField s = field("s", intType(), true);
        KekropPlainMethod compute =
                staticMethod(
                        binaryName,
                        "compute",
                        intType(),
                        incdec(readStaticField(binaryName, s), UnaryOperator.DECREMENT, false),
                        incdec(readStaticField(binaryName, s), UnaryOperator.DECREMENT, false),
                        returnOf(readStaticField(binaryName, s)));
        KekropPlainClass model = plainClass(binaryName).withField(s).withMethod(compute).build();
        assertThat(load(binaryName, model).getDeclaredMethod("compute").invoke(null)).isEqualTo(-2);
    }

    // BYTECODE-FLOW-11
    @Test
    @DisplayName("static int field postfix S++ yields the old value")
    void staticFieldPostfixValue() throws Exception {
        // static int S;  int r = S++; return r * 10 + S;  → r = 0, S = 1 → 1
        String binaryName = "org.kekrop.bytecode.generated.IncDecLvalue_staticPostfix";
        KekropClassField s = field("s", intType(), true);
        KekropLocalVariable r = local("r", intType());
        KekropPlainMethod compute =
                staticMethod(
                        binaryName,
                        "compute",
                        intType(),
                        define(
                                r,
                                incdec(
                                        readStaticField(binaryName, s),
                                        UnaryOperator.INCREMENT,
                                        false)),
                        returnOf(
                                add(
                                        multiply(ref(r), intLiteral(10)),
                                        readStaticField(binaryName, s))));
        KekropPlainClass model = plainClass(binaryName).withField(s).withMethod(compute).build();
        assertThat(load(binaryName, model).getDeclaredMethod("compute").invoke(null)).isEqualTo(1);
    }

    // BYTECODE-FLOW-11
    @Test
    @DisplayName("instance int field postfix this.x++ (dup_x1) yields the old value")
    void instanceIntFieldPostfixValue() throws Exception {
        // instance int x;  int r = this.x++; return r * 10 + this.x;  → r = 0, x = 1 → 1
        String binaryName = "org.kekrop.bytecode.generated.IncDecLvalue_instancePostfix";
        KekropClassField x = field("x", intType(), false);
        KekropLocalVariable r = local("r", intType());
        KekropConstructor constructor = defaultConstructor(binaryName);
        KekropPlainMethod compute =
                instanceMethod(
                        binaryName,
                        "compute",
                        intType(),
                        define(r, incdec(readThisField(x), UnaryOperator.INCREMENT, false)),
                        returnOf(add(multiply(ref(r), intLiteral(10)), readThisField(x))));
        KekropPlainClass model =
                plainClass(binaryName)
                        .withField(x)
                        .withConstructor(constructor)
                        .withMethod(compute)
                        .build();

        Class<?> loaded = load(binaryName, model);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        assertThat(loaded.getDeclaredMethod("compute").invoke(instance)).isEqualTo(1);
    }

    // BYTECODE-FLOW-11
    @Test
    @DisplayName("instance long field prefix ++this.bits (dup2_x1) yields the new value")
    void instanceLongFieldPrefixValue() throws Exception {
        // instance long bits = 10;  long r = ++this.bits; return r;  → 11
        String binaryName = "org.kekrop.bytecode.generated.IncDecLvalue_instanceLongPrefix";
        KekropClassField bits = field("bits", longType(), false);
        KekropLocalVariable r = local("r", longType());
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .withStatement(assignThisField(bits, longLiteral(10)))
                        .build();
        KekropPlainMethod compute =
                instanceMethod(
                        binaryName,
                        "compute",
                        longType(),
                        define(r, incdec(readThisField(bits), UnaryOperator.INCREMENT, true)),
                        returnOf(ref(r)));
        KekropPlainClass model =
                plainClass(binaryName)
                        .withField(bits)
                        .withConstructor(constructor)
                        .withMethod(compute)
                        .build();

        Class<?> loaded = load(binaryName, model);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        assertThat(loaded.getDeclaredMethod("compute").invoke(instance)).isEqualTo(11L);
    }

    // BYTECODE-FLOW-11
    @Test
    @DisplayName("int array element postfix a[0]++ (dup_x2) yields the old value")
    void arrayIntPostfixValue() throws Exception {
        // int[] a = {5};  int r = a[0]++; return r * 10 + a[0];  → r = 5, a[0] = 6 → 56
        String binaryName = "org.kekrop.bytecode.generated.IncDecLvalue_arrayPostfix";
        KekropLocalVariable a = local("a", arrayType(intType()));
        KekropLocalVariable r = local("r", intType());
        KekropPlainMethod compute =
                staticMethod(
                        binaryName,
                        "compute",
                        intType(),
                        define(a, arrayInitializer(intType(), intLiteral(5))),
                        define(
                                r,
                                incdec(
                                        arrayAccess(ref(a), intLiteral(0)),
                                        UnaryOperator.INCREMENT,
                                        false)),
                        returnOf(
                                add(
                                        multiply(ref(r), intLiteral(10)),
                                        arrayAccess(ref(a), intLiteral(0)))));
        KekropPlainClass model = plainClass(binaryName).withMethod(compute).build();
        assertThat(load(binaryName, model).getDeclaredMethod("compute").invoke(null)).isEqualTo(56);
    }

    // BYTECODE-FLOW-11
    @Test
    @DisplayName("long array element prefix ++a[0] (dup2_x2) yields the new value")
    void arrayLongPrefixValue() throws Exception {
        // long[] a = {10};  long r = ++a[0]; return r;  → 11
        String binaryName = "org.kekrop.bytecode.generated.IncDecLvalue_arrayLongPrefix";
        KekropLocalVariable a = local("a", arrayType(longType()));
        KekropLocalVariable r = local("r", longType());
        KekropPlainMethod compute =
                staticMethod(
                        binaryName,
                        "compute",
                        longType(),
                        define(a, arrayInitializer(longType(), longLiteral(10))),
                        define(
                                r,
                                incdec(
                                        arrayAccess(ref(a), intLiteral(0)),
                                        UnaryOperator.INCREMENT,
                                        true)),
                        returnOf(ref(r)));
        KekropPlainClass model = plainClass(binaryName).withMethod(compute).build();
        assertThat(load(binaryName, model).getDeclaredMethod("compute").invoke(null))
                .isEqualTo(11L);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static KekropClassField field(String name, KekropType type, boolean isStatic) {
        KekropClassFieldBuilder builder =
                new KekropClassFieldBuilder(name, type).withAccessLevel(AccessLevel.PUBLIC);
        if (isStatic) {
            builder.withModifier(KekropModifier.STATIC);
        }
        return builder.build();
    }

    private static KekropExpression incdec(
            KekropExpression target, UnaryOperator operator, boolean prefix) {
        return new UnaryOperationExpressionBuilder()
                .withExpression(target)
                .withOperator(operator)
                .withPrefix(prefix)
                .build();
    }

    private static KekropExpression readThisField(KekropClassField field) {
        return new FieldAccessorExpressionBuilder()
                .withTarget(new ThisExpressionBuilder().build())
                .withField(field)
                .build();
    }

    private static KekropStatement assignThisField(KekropClassField field, KekropExpression value) {
        return new VariableAssignmentStatementBuilder()
                .withTarget(readThisField(field))
                .withValue(value)
                .build();
    }

    private static KekropExpression readStaticField(String binaryName, KekropClassField field) {
        return new FieldAccessorExpressionBuilder()
                .withTarget(
                        new StaticClassReferenceBuilder().withType(complexType(binaryName)).build())
                .withField(field)
                .build();
    }

    private static KekropExpression arrayAccess(KekropExpression target, KekropExpression index) {
        return new ArrayAccessExpressionBuilder().withTarget(target).withIndex(index).build();
    }

    private static KekropExpression arrayInitializer(
            KekropType elementType, KekropExpression... elements) {
        NewArrayExpressionBuilder builder = new NewArrayExpressionBuilder().withType(elementType);
        for (KekropExpression element : elements) {
            builder.withInitializer(element);
        }
        return builder.build();
    }

    private static KekropConstructor defaultConstructor(String binaryName) {
        return new KekropConstructorBuilder()
                .withOwnClass(owner(binaryName))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(new SuperConstructorInvocationBuilder().build())
                .build();
    }

    private static KekropPlainClassBuilder plainClass(String binaryName) {
        return new KekropPlainClassBuilder()
                .withQName(binaryName)
                .withAccessLevel(AccessLevel.PUBLIC);
    }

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

    private static KekropPlainMethod instanceMethod(
            String binaryName, String name, KekropType returnType, KekropStatement... body) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(name, returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC);
        for (KekropStatement statement : body) {
            builder.withStatement(statement);
        }
        return builder.build();
    }

    private static KekropStatement define(
            KekropLocalVariable variable, KekropExpression initializer) {
        return new VariableDefinitionStatementBuilder()
                .withLocalVariable(variable)
                .withInitializer(initializer)
                .build();
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropExpression add(KekropExpression left, KekropExpression right) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(left)
                .withOperator(BinaryOperator.PLUS)
                .withRight(right)
                .build();
    }

    private static KekropExpression multiply(KekropExpression left, KekropExpression right) {
        return new BinaryOperationExpressionBuilder()
                .withLeft(left)
                .withOperator(BinaryOperator.MULTIPLY)
                .withRight(right)
                .build();
    }

    private static KekropExpression ref(KekropLocalVariable variable) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(variable).build();
    }

    private static KekropLocalVariable local(String name, KekropType type) {
        return new KekropLocalVariableBuilder(name, type).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression longLiteral(long value) {
        return new LongLiteralExpressionBuilder().withValue(value).build();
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

    private static KekropType arrayType(KekropType componentType) {
        return new KekropArrayTypeBuilder().withType(componentType).build();
    }

    private static org.kekrop.model.ast.type.complex.KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    private static Class<?> load(String binaryName, KekropPlainClass model) {
        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        return new BytesClassLoader().define(binaryName, bytes);
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
