package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.super_.SuperExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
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
 * Step-C happy-path specification for the write-side body back-end: a generated body reading and writing
 * {@code super.field} (a {@link org.kekrop.model.ast.expression.super_.SuperExpression} receiver) is lowered to
 * {@code getfield}/{@code putfield} whose owner is the current class's superclass, passes the JDK verifier through
 * {@code BytecodeAssertions}, then loads and executes with the expected result.
 * <p>
 * Oracle is execution (BYTECODE-OPACITY-8): the generated {@code Sub} extends a real {@link Base}
 * with a {@code public int shared}; {@code roundTrip()} writes {@code super.shared = 7} then returns
 * {@code super.shared}, so a correct owner resolution yields {@code 7}.
 */
@DisplayName("generated bodies reading/writing super.field execute as built")
class GeneratedBodySuperFieldAccessTest {

    /** A real (compiled) superclass with an instance field, so the generated subclass links and runs against it. */
    public static class Base {
        // Read/written by the generated body under test via getfield/putfield (super.shared), not
        // from Java source.
        @SuppressWarnings("unused")
        public int shared;

        public Base() {}
    }

    // BYTECODE-ACCESS-1
    @Test
    @DisplayName("super.shared = 7; return super.shared — putfield then getfield on the superclass")
    void writesAndReadsSuperField() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.SuperField_roundTrip";
        String baseName = Base.class.getName();
        KekropClassField shared =
                new KekropClassFieldBuilder("shared", intType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        KekropStatement write =
                new VariableAssignmentStatementBuilder()
                        .withTarget(superField(shared))
                        .withValue(intLiteral(7))
                        .build();
        KekropPlainMethod roundTrip =
                new KekropPlainMethodBuilder("roundTrip", returnType(intType()))
                        .withOwnClass(plainOwner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(write)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(superField(shared))
                                        .build())
                        .build();

        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withSuperClass(complexType(baseName))
                        .withConstructor(
                                new KekropConstructorBuilder()
                                        .withOwnClass(plainOwner(binaryName))
                                        .withAccessLevel(AccessLevel.PUBLIC)
                                        .withStatement(
                                                new SuperConstructorInvocationBuilder().build())
                                        .build())
                        .withMethod(roundTrip)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(
                bytes, GeneratedBodySuperFieldAccessTest.class.getClassLoader());
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        Object instance = loaded.getDeclaredConstructor().newInstance();
        assertThat(loaded.getDeclaredMethod("roundTrip").invoke(instance)).isEqualTo(7);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static KekropExpression superField(KekropClassField field) {
        return new FieldAccessorExpressionBuilder()
                .withTarget(new SuperExpressionBuilder().build())
                .withField(field)
                .build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropClass<?> plainOwner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
    }

    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
