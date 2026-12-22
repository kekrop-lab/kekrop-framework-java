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
import org.kekrop.model.ast.expression.literal.char_.CharLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.float_.FloatLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a generated body
 * that {@code return}s one of the wide / extra numeric literals — {@code long}, {@code float},
 * {@code double} (new model nodes, category-2 on the stack) and {@code char} (category-1, returned as an
 * int) — is lowered to a {@code Code} attribute, passes {@code BytecodeAssertions}, then loads and
 * returns the built value.
 * <p>
 * The oracle is <strong>execution</strong>, not a round-trip (BYTECODE-OPACITY-8/BYTECODE-LOWERING-1). Both
 * the short-form constant opcodes ({@code LCONST_1}/{@code FCONST_2}/{@code DCONST_1}) and the general
 * {@code LDC} path are exercised, since the emitter selects between them.
 */
@DisplayName("generated bodies returning long/float/double/char literals execute as built")
class GeneratedBodyNumericLiteralReturnTest {

    // BYTECODE-LOWERING-5
    @Test
    @DisplayName("return 9000000000L — a wide long literal is lowered (LDC2_W; LRETURN)")
    void methodReturningWideLongLiteralReturnsThatValue() throws Exception {
        KekropExpression literal =
                new LongLiteralExpressionBuilder().withValue(9_000_000_000L).build();
        Method method = generateStaticReturn("wideLong", simpleType(SimpleTypeEnum.LONG), literal);
        assertThat(method.invoke(null)).isEqualTo(9_000_000_000L);
    }

    @Test
    @DisplayName("return 1L — a small long literal uses the short form (LCONST_1; LRETURN)")
    void methodReturningShortFormLongLiteralReturnsThatValue() throws Exception {
        KekropExpression literal = new LongLiteralExpressionBuilder().withValue(1L).build();
        Method method = generateStaticReturn("oneLong", simpleType(SimpleTypeEnum.LONG), literal);
        assertThat(method.invoke(null)).isEqualTo(1L);
    }

    // BYTECODE-LOWERING-5
    @Test
    @DisplayName("return 3.14f — a general float literal is lowered (LDC; FRETURN)")
    void methodReturningGeneralFloatLiteralReturnsThatValue() throws Exception {
        KekropExpression literal = new FloatLiteralExpressionBuilder().withValue(3.14f).build();
        Method method = generateStaticReturn("pi", simpleType(SimpleTypeEnum.FLOAT), literal);
        assertThat(method.invoke(null)).isEqualTo(3.14f);
    }

    @Test
    @DisplayName("return 2.0f — a float literal uses the short form (FCONST_2; FRETURN)")
    void methodReturningShortFormFloatLiteralReturnsThatValue() throws Exception {
        KekropExpression literal = new FloatLiteralExpressionBuilder().withValue(2.0f).build();
        Method method = generateStaticReturn("twoFloat", simpleType(SimpleTypeEnum.FLOAT), literal);
        assertThat(method.invoke(null)).isEqualTo(2.0f);
    }

    // BYTECODE-LOWERING-5
    @Test
    @DisplayName("return 2.718281828 — a general double literal is lowered (LDC2_W; DRETURN)")
    void methodReturningGeneralDoubleLiteralReturnsThatValue() throws Exception {
        KekropExpression literal =
                new DoubleLiteralExpressionBuilder().withValue(2.718281828).build();
        Method method = generateStaticReturn("euler", simpleType(SimpleTypeEnum.DOUBLE), literal);
        assertThat(method.invoke(null)).isEqualTo(2.718281828);
    }

    @Test
    @DisplayName("return 1.0 — a double literal uses the short form (DCONST_1; DRETURN)")
    void methodReturningShortFormDoubleLiteralReturnsThatValue() throws Exception {
        KekropExpression literal = new DoubleLiteralExpressionBuilder().withValue(1.0).build();
        Method method =
                generateStaticReturn("oneDouble", simpleType(SimpleTypeEnum.DOUBLE), literal);
        assertThat(method.invoke(null)).isEqualTo(1.0);
    }

    // BYTECODE-LOWERING-5
    @Test
    @DisplayName("return 'A' — a char literal is lowered as an int push (BIPUSH 65; IRETURN)")
    void methodReturningCharLiteralReturnsThatValue() throws Exception {
        KekropExpression literal = new CharLiteralExpressionBuilder().withValue('A').build();
        Method method = generateStaticReturn("letter", simpleType(SimpleTypeEnum.CHAR), literal);
        assertThat(method.invoke(null)).isEqualTo('A');
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /**
     * Builds a plain class with one {@code public static} method named {@code methodName} of the given
     * return type whose body is {@code return <value>;}, writes it, verifies the bytes, loads the class and
     * returns the reflective {@link Method} ready to invoke (the execution oracle, {@code
     * BYTECODE-OPACITY-8/BYTECODE-LOWERING-1}).
     */
    private static Method generateStaticReturn(
            String methodName, KekropType returnType, KekropExpression value) throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.NumericReturn_" + methodName;
        KekropPlainMethod method =
                new KekropPlainMethodBuilder(methodName, returnType(returnType))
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
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        return loaded.getDeclaredMethod(methodName);
    }

    /** A bare plain class with the given qualified name, used only as a member's {@code ownClass}. */
    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropType simpleType(SimpleTypeEnum kind) {
        return new KekropSimpleTypeBuilder().withType(kind).build();
    }

    /** Wraps a raw type as a method return type. */
    private static org.kekrop.model.ast.returntype.KekropReturnType returnType(KekropType type) {
        return new org.kekrop.model.ast.returntype.KekropReturnTypeBuilder(type).build();
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
