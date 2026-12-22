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
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReference;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReferenceBuilder;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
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
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body that
 * reads and writes fields is lowered to {@code getfield}/{@code putfield} (instance, on a {@code this}
 * receiver) and {@code getstatic}/{@code putstatic} (static, on a {@link StaticClassReference}), passes the JDK verifier through
 * {@code BytecodeAssertions}, then loads and executes with the expected result.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8). Each read is paired with a
 * preceding write so the observed value proves both directions. Field owner and descriptor are derived from
 * the modeled field plus the lowering context (the current class for {@code this.field}, the referenced
 * class for a static access), so no undocumented contract is involved.
 */
@DisplayName("generated bodies reading/writing fields execute as built")
class GeneratedBodyFieldAccessTest {

    // BYTECODE-ACCESS-1
    @Test
    @DisplayName("this.x = 42 in <init>; return this.x — putfield then getfield")
    void writesAndReadsInstanceIntField() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Field_instanceInt";
        KekropClassField x = field("x", intType(), false);
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .withStatement(assignThisField(x, intLiteral(42)))
                        .build();
        KekropPlainMethod getX =
                instanceMethod(binaryName, "getX", intType(), returnOf(readThisField(x)));
        KekropPlainClass model =
                plainClass(binaryName)
                        .withField(x)
                        .withConstructor(constructor)
                        .withMethod(getX)
                        .build();

        Class<?> loaded = load(binaryName, model);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        assertThat(loaded.getDeclaredMethod("getX").invoke(instance)).isEqualTo(42);
    }

    @Test
    @DisplayName(
            "this.bits = 9000000000L in <init>; return this.bits — a category-2 instance field")
    void writesAndReadsInstanceLongField() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Field_instanceLong";
        KekropClassField bits = field("bits", longType(), false);
        KekropConstructor constructor =
                new KekropConstructorBuilder()
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .withStatement(
                                assignThisField(
                                        bits,
                                        new LongLiteralExpressionBuilder()
                                                .withValue(9_000_000_000L)
                                                .build()))
                        .build();
        KekropPlainMethod getBits =
                instanceMethod(binaryName, "getBits", longType(), returnOf(readThisField(bits)));
        KekropPlainClass model =
                plainClass(binaryName)
                        .withField(bits)
                        .withConstructor(constructor)
                        .withMethod(getBits)
                        .build();

        Class<?> loaded = load(binaryName, model);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        assertThat(loaded.getDeclaredMethod("getBits").invoke(instance)).isEqualTo(9_000_000_000L);
    }

    // BYTECODE-ACCESS-1
    @Test
    @DisplayName("ClassName.s = 7; return ClassName.s — putstatic then getstatic")
    void writesAndReadsStaticIntField() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.Field_staticInt";
        KekropClassField s = field("s", intType(), true);
        KekropPlainMethod compute =
                staticMethod(
                        binaryName,
                        "compute",
                        intType(),
                        assignStaticField(binaryName, s, intLiteral(7)),
                        returnOf(readStaticField(binaryName, s)));
        KekropPlainClass model = plainClass(binaryName).withField(s).withMethod(compute).build();

        Method method = load(binaryName, model).getDeclaredMethod("compute");
        assertThat(method.invoke(null)).isEqualTo(7);
    }

    // Pins BYTECODE-ACCESS-1
    @Test
    @DisplayName(
            "this.s for a static field — a static access without a StaticClassReference receiver fails fast")
    void staticFieldAccessWithoutStaticClassReferenceFailsFast() {
        String binaryName = "org.kekrop.bytecode.generated.Field_staticViaThis";
        KekropClassField s = field("s", intType(), true);
        KekropPlainMethod read =
                instanceMethod(binaryName, "readS", intType(), returnOf(readThisField(s)));
        KekropPlainClass model = plainClass(binaryName).withField(s).withMethod(read).build();

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasRootCauseInstanceOf(UnsupportedOperationException.class)
                .rootCause()
                .hasMessageContaining("must be qualified by a class reference");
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

    private static KekropStatement assignStaticField(
            String binaryName, KekropClassField field, KekropExpression value) {
        return new VariableAssignmentStatementBuilder()
                .withTarget(readStaticField(binaryName, field))
                .withValue(value)
                .build();
    }

    private static KekropPlainClassBuilder plainClass(String binaryName) {
        return new KekropPlainClassBuilder()
                .withQName(binaryName)
                .withAccessLevel(AccessLevel.PUBLIC);
    }

    private static KekropPlainMethod instanceMethod(
            String binaryName, String name, KekropType returnType, KekropStatement body) {
        return new KekropPlainMethodBuilder(name, returnType(returnType))
                .withOwnClass(owner(binaryName))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(body)
                .build();
    }

    private static KekropPlainMethod staticMethod(
            String binaryName,
            String name,
            KekropType returnType,
            KekropStatement first,
            KekropStatement second) {
        return new KekropPlainMethodBuilder(name, returnType(returnType))
                .withOwnClass(owner(binaryName))
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(first)
                .withStatement(second)
                .build();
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

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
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
