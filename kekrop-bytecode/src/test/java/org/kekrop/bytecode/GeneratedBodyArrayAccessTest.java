package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.arrayaccess.ArrayAccessExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.newarr.NewArrayExpressionBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.assignment.VariableAssignmentStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body that
 * reads ({@code array[index]}) or writes ({@code array[index] = value}) an array element is lowered to the
 * array reference, the index and the typed {@code ?ALOAD}/{@code ?ASTORE} (keyed by the element type derived
 * from the target's array descriptor), passes {@code BytecodeAssertions}, then loads and executes.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8): the array is created in a local,
 * then indexed. {@code array.length} ({@code arraylength}) has no model node yet and is a
 * later sub-slice.
 */
@DisplayName("generated bodies accessing array elements execute as built")
class GeneratedBodyArrayAccessTest {

    // BYTECODE-CREATION-3
    @Test
    @DisplayName("int[] a = {10,20,30}; return a[1]; — IALOAD")
    void readsIntElement() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ArrayAccess_readInt";
        KekropLocalVariable a = local("a", arrayType(simpleType(SimpleTypeEnum.INT)));
        KekropPlainMethod method =
                staticMethod(
                        binaryName,
                        "compute",
                        simpleType(SimpleTypeEnum.INT),
                        define(
                                a,
                                arrayInitializer(
                                        simpleType(SimpleTypeEnum.INT),
                                        intLiteral(10),
                                        intLiteral(20),
                                        intLiteral(30))),
                        returnOf(arrayAccess(reference(a), intLiteral(1))));

        assertThat(buildAndLoadStatic(binaryName, "compute", method).invoke(null)).isEqualTo(20);
    }

    // BYTECODE-CREATION-3
    @Test
    @DisplayName("int[] a = new int[3]; a[2] = 7; return a[2]; — IASTORE then IALOAD")
    void writesThenReadsIntElement() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ArrayAccess_writeInt";
        KekropLocalVariable a = local("a", arrayType(simpleType(SimpleTypeEnum.INT)));
        KekropStatement store =
                new VariableAssignmentStatementBuilder()
                        .withTarget(arrayAccess(reference(a), intLiteral(2)))
                        .withValue(intLiteral(7))
                        .build();
        KekropPlainMethod method =
                staticMethod(
                        binaryName,
                        "compute",
                        simpleType(SimpleTypeEnum.INT),
                        define(a, sizedArray(simpleType(SimpleTypeEnum.INT), intLiteral(3))),
                        store,
                        returnOf(arrayAccess(reference(a), intLiteral(2))));

        assertThat(buildAndLoadStatic(binaryName, "compute", method).invoke(null)).isEqualTo(7);
    }

    @Test
    @DisplayName("String[] s = {\"x\",\"y\"}; return s[0]; — AALOAD")
    void readsReferenceElement() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ArrayAccess_readRef";
        KekropLocalVariable s = local("s", arrayType(complexType("java.lang.String")));
        KekropPlainMethod method =
                staticMethod(
                        binaryName,
                        "compute",
                        complexType("java.lang.String"),
                        define(
                                s,
                                arrayInitializer(
                                        complexType("java.lang.String"),
                                        stringLiteral("x"),
                                        stringLiteral("y"))),
                        returnOf(arrayAccess(reference(s), intLiteral(0))));

        assertThat(buildAndLoadStatic(binaryName, "compute", method).invoke(null)).isEqualTo("x");
    }

    @Test
    @DisplayName("long[] l = {5L}; return l[0]; — LALOAD (a category-2 element)")
    void readsLongElement() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ArrayAccess_readLong";
        KekropLocalVariable l = local("l", arrayType(simpleType(SimpleTypeEnum.LONG)));
        KekropPlainMethod method =
                staticMethod(
                        binaryName,
                        "compute",
                        simpleType(SimpleTypeEnum.LONG),
                        define(
                                l,
                                arrayInitializer(simpleType(SimpleTypeEnum.LONG), longLiteral(5L))),
                        returnOf(arrayAccess(reference(l), intLiteral(0))));

        assertThat(buildAndLoadStatic(binaryName, "compute", method).invoke(null)).isEqualTo(5L);
    }

    // BYTECODE-CREATION-3
    @Test
    @DisplayName("int[] a = new int[3]; return a[1L]; — a non-int index is guarded and fails fast")
    void nonIntIndexFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.ArrayAccess_longIndex";
        KekropLocalVariable a = local("a", arrayType(simpleType(SimpleTypeEnum.INT)));
        KekropPlainMethod method =
                staticMethod(
                        binaryName,
                        "compute",
                        simpleType(SimpleTypeEnum.INT),
                        define(a, sizedArray(simpleType(SimpleTypeEnum.INT), intLiteral(3))),
                        returnOf(arrayAccess(reference(a), longLiteral(1L))));
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(method)
                        .build();

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("array index must be an int");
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
        return new BytesClassLoader().define(binaryName, bytes).getDeclaredMethod(methodName);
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

    private static KekropExpression sizedArray(KekropType elementType, KekropExpression size) {
        return new NewArrayExpressionBuilder().withType(elementType).withDimension(size).build();
    }

    private static KekropLocalVariable local(String name, KekropType type) {
        return new KekropLocalVariableBuilder(name, type).build();
    }

    private static KekropStatement define(
            KekropLocalVariable variable, KekropExpression initializer) {
        return new VariableDefinitionStatementBuilder()
                .withLocalVariable(variable)
                .withInitializer(initializer)
                .build();
    }

    private static KekropExpression reference(KekropLocalVariable variable) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(variable).build();
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropType arrayType(KekropType componentType) {
        return new KekropArrayTypeBuilder().withType(componentType).build();
    }

    private static KekropType simpleType(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    private static KekropType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression longLiteral(long value) {
        return new LongLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression stringLiteral(String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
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
