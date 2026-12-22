package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Happy-path specification for the <strong>write-side body back-end</strong>: a plain class
 * whose members carry a generated body AST is lowered to a {@code Code} attribute by
 * {@link BytecodeMapper#write(KekropClass)}, passes {@code BytecodeAssertions}, and then loads and
 * executes with the expected behavior.
 * <p>
 * The oracle is <strong>execution</strong>, not a round-trip (BYTECODE-OPACITY-8/BYTECODE-LOWERING-1):
 * there is no read side for a generated body, so each test builds the model AST, writes it, verifies the
 * bytes, loads the class with a throwaway {@link BytesClassLoader}, invokes reflectively, and asserts the
 * observed behavior. The fully-generated class carries no opaque body, so the no-bytes
 * {@link BytecodeMapper#write(KekropClass)} overload is used (not {@code write(model, originalBytes)}).
 * <p>
 * Scope (carrier: {@link KekropPlainClass} only) — an empty-arg {@code super()} default
 * constructor, a bare {@code return;}, and {@code return <int-literal>}. The remaining literal kinds are
 * later sub-slices; argument-bearing {@code super(...)}/{@code this(...)} are covered by
 * {@code GeneratedBodyConstructorArgumentsTest}.
 */
@DisplayName("generated method/constructor bodies execute as built")
class GeneratedBodyExecutionTest {

    // BYTECODE-CONSTRUCTORS-2, BYTECODE-LOWERING-1
    @Test
    @DisplayName("A default constructor (super()) is generated, so the class instantiates")
    void defaultConstructorIsGeneratedAndInstantiates() throws Exception {
        // Arrange: a public class whose only member is a default constructor whose body is a single
        // empty-arg super() — the emitter must lower it to aload_0; invokespecial Object.<init>()V;
        // return.
        String binaryName = "org.kekrop.bytecode.generated.DefaultCtorSample";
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
                        .build();

        // Act: a fully generated class has no opaque body, so the no-bytes write overload is used.
        byte[] bytes = new BytecodeMapper().write(model);

        // Assert (validity + behavior): the bytes verify, and the class instantiates without error.
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        assertThat(instance).isInstanceOf(loaded);
    }

    // BYTECODE-LOWERING-1
    @Test
    @DisplayName("A void method with a bare return is generated and runs without error")
    void voidMethodWithBareReturnIsGeneratedAndExecutes() throws Exception {
        // Arrange: a public static void method whose body is a single `return;`
        // (ReturnStatement(null)).
        // Static keeps this case independent of the constructor slice (no instance needed to
        // invoke).
        String binaryName = "org.kekrop.bytecode.generated.VoidReturnSample";
        KekropPlainMethod run =
                new KekropPlainMethodBuilder("run", returnType(voidType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(new ReturnStatementBuilder().withExpression(null).build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(run)
                        .build();

        // Act
        byte[] bytes = new BytecodeMapper().write(model);

        // Assert: the bytes verify and the method returns normally (a null result for a void
        // invoke).
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        Method runMethod = loaded.getDeclaredMethod("run");
        assertThat(runMethod.invoke(null)).isNull();
    }

    // BYTECODE-LOWERING-1, BYTECODE-LOWERING-5
    @Test
    @DisplayName("A method returning an int literal is generated and returns that value")
    void methodReturningIntLiteralIsGeneratedAndReturnsThatValue() throws Exception {
        // Arrange: a public static int method whose body is `return 42;`
        // (ReturnStatement(IntLiteralExpression(42))) — the emitter must lower the literal then
        // IRETURN.
        String binaryName = "org.kekrop.bytecode.generated.IntReturnSample";
        IntLiteralExpression literal = new IntLiteralExpressionBuilder().withValue(42).build();
        KekropPlainMethod answer =
                new KekropPlainMethodBuilder("answer", returnType(intType()))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(new ReturnStatementBuilder().withExpression(literal).build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(answer)
                        .build();

        // Act
        byte[] bytes = new BytecodeMapper().write(model);

        // Assert: the bytes verify and the method returns the built literal value.
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        Method answerMethod = loaded.getDeclaredMethod("answer");
        assertThat(answerMethod.invoke(null)).isEqualTo(42);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /** A bare plain class with the given qualified name, used only as a member's {@code ownClass}. */
    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    }

    private static KekropType voidType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.VOID).build();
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
