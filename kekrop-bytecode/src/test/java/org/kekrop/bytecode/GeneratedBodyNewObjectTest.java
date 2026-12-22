package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body that
 * returns an object creation {@code new T(args)} is lowered to {@code NEW T; DUP; <args>;
 * invokespecial T.<init>(...)V} — the constructor descriptor synthesised from the argument expression types —
 * passes {@code BytecodeAssertions}, then loads and instantiates the modeled type.
 * <p>
 * The oracle is <strong>execution</strong> (BYTECODE-OPACITY-8): the created instance is the
 * expected type and reflects the constructor arguments. Anonymous-class bodies ({@code new T(){…}}) are a
 * later sub-slice.
 */
@DisplayName("generated bodies creating objects execute as built")
class GeneratedBodyNewObjectTest {

    // BYTECODE-CREATION-1
    @Test
    @DisplayName("return new Object() — NEW; DUP; invokespecial <init>()V")
    void createsObjectWithNoArgConstructor() throws Exception {
        Object result =
                compute("object", complexType("java.lang.Object"), newObject("java.lang.Object"));
        assertThat(result).isExactlyInstanceOf(Object.class);
    }

    // BYTECODE-CREATION-1
    @Test
    @DisplayName("return new String(\"abc\") — a one-reference-argument constructor")
    void createsStringFromReferenceArgument() throws Exception {
        KekropExpression creation = newObject("java.lang.String", stringLiteral("abc"));
        Object result = compute("string", complexType("java.lang.String"), creation);
        // A fresh instance equal in content but distinct from the interned literal proves NEW
        // actually allocated.
        assertThat(result).isEqualTo("abc").isNotSameAs("abc");
    }

    // BYTECODE-CREATION-1
    @Test
    @DisplayName("return new ArrayList(10) — a one-primitive-argument constructor")
    void createsArrayListFromIntCapacity() throws Exception {
        KekropExpression creation = newObject("java.util.ArrayList", intLiteral(10));
        Object result = compute("list", complexType("java.util.ArrayList"), creation);
        assertThat(result).isInstanceOf(ArrayList.class);
        assertThat((List<?>) result).isEmpty();
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /**
     * Builds a static method {@code <returnType> name() { return <value>; }}, writes/verifies/loads the class,
     * and invokes the method reflectively (the execution oracle).
     */
    private static Object compute(String name, KekropType returnType, KekropExpression value)
            throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.New_" + name;
        KekropPlainMethod method =
                new KekropPlainMethodBuilder(name, returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(new ReturnStatementBuilder().withExpression(value).build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(method)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Method loaded = new BytesClassLoader().define(binaryName, bytes).getDeclaredMethod(name);
        return loaded.invoke(null);
    }

    private static KekropExpression newObject(String qName, KekropExpression... arguments) {
        NewExpressionBuilder builder = new NewExpressionBuilder().withType(complexType(qName));
        for (KekropExpression argument : arguments) {
            builder.withArgument(argument);
        }
        return builder.build();
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropExpression stringLiteral(String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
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
