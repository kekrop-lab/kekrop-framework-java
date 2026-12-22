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
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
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
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Step-D happy-path specification for the write-side body back-end: a generated body reading and writing a
 * field on an <em>arbitrary</em> receiver (a local variable here) is lowered to {@code getfield}/{@code putfield}
 * whose owner is the receiver's static reference type, passes {@code BytecodeAssertions}, then loads and
 * executes with the expected result.
 * <p>
 * Oracle is execution (BYTECODE-OPACITY-8): {@code Holder h = new Holder(); h.x = 9; return h.x;}
 * resolves the {@code putfield}/{@code getfield} owner from the local's type ({@link Holder}) and yields
 * {@code 9}.
 */
@DisplayName("generated bodies reading/writing a field on an arbitrary receiver execute as built")
class GeneratedBodyReceiverFieldAccessTest {

    /** A real (compiled) class with a public instance field, used as the field-access receiver type. */
    public static class Holder {
        // Read/written by the generated body under test via getfield/putfield, not from Java source
        // .
        @SuppressWarnings("unused")
        public int x;

        public Holder() {}
    }

    // BYTECODE-ACCESS-1
    @Test
    @DisplayName(
            "Holder h = new Holder(); h.x = 9; return h.x — owner derived from the local's type")
    void writesAndReadsFieldOnLocalReceiver() throws Exception {
        String binaryName = "org.kekrop.bytecode.generated.ReceiverField_local";
        String holderName = Holder.class.getName();
        KekropComplexType holderType = complexType(holderName);

        KekropLocalVariable h = new KekropLocalVariableBuilder("h", holderType).build();
        KekropClassField x =
                new KekropClassFieldBuilder("x", intType())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        // Holder h = new Holder();
        KekropStatement define =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(h)
                        .withInitializer(new NewExpressionBuilder().withType(holderType).build())
                        .build();
        // h.x = 9;
        KekropStatement write =
                new VariableAssignmentStatementBuilder()
                        .withTarget(localField(h, x))
                        .withValue(intLiteral(9))
                        .build();
        // return h.x;
        KekropStatement read =
                new ReturnStatementBuilder().withExpression(localField(h, x)).build();

        KekropPlainMethod viaLocal =
                new KekropPlainMethodBuilder("viaLocal", returnType(intType()))
                        .withOwnClass(plainOwner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(define)
                        .withStatement(write)
                        .withStatement(read)
                        .build();

        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(viaLocal)
                        .build();

        byte[] bytes = new BytecodeMapper().write(model);
        BytecodeAssertions.assertValid(bytes);
        Class<?> loaded = new BytesClassLoader().define(binaryName, bytes);
        java.lang.reflect.Method method = loaded.getDeclaredMethod("viaLocal");
        method.setAccessible(true);
        assertThat(method.invoke(null)).isEqualTo(9);
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static KekropExpression localField(KekropLocalVariable local, KekropClassField field) {
        return new FieldAccessorExpressionBuilder()
                .withTarget(
                        new LocalVariableReferenceExpressionBuilder()
                                .withLocalVariable(local)
                                .build())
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
