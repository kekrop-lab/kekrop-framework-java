package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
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
 * Pins the <strong>anonymous-class-body</strong> limitation
 * (BYTECODE-CREATION-12,
 *): a generated method body whose {@link org.kekrop.model.ast.expression.new_.NewExpression}
 * carries the anonymous-class form ({@code getBody() != null}) is rejected, not silently mis-emitted.
 * <p>
 * Asserted through the <strong>public facade</strong> ({@link BytecodeMapper#write(KekropClass)}) —
 * per the facade contract ({@code BytecodeMapper} class Javadoc) {@link BytecodeException} is the
 * <em>only</em> failure type {@code write} throws, wrapping the lower-level guard
 * ({@code ExpressionEmitter.emitNew}, the anonymous-class-body message) rather than letting a raw
 * {@link UnsupportedOperationException} escape.
 */
@DisplayName("an anonymous-class NewExpression body fails fast through the facade")
class GeneratedBodyAnonymousClassFailFastTest {

    // BYTECODE-CREATION-12
    @Test
    @DisplayName("write() on a body containing new T(){...} throws BytecodeException")
    void writeRejectsAnonymousClassBodyAsBytecodeException() {
        String binaryName = "org.kekrop.bytecode.generated.AnonymousBodyGap3";
        KekropType returnType = complexType("java.lang.Object");
        KekropExpression anonymousNew =
                new NewExpressionBuilder()
                        .withType(complexType("java.lang.Object"))
                        .withBody(anonymousBody(binaryName + "$1"))
                        .build();
        KekropPlainMethod method =
                new KekropPlainMethodBuilder("create", returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(
                                new ReturnStatementBuilder().withExpression(anonymousNew).build())
                        .build();
        KekropPlainClass model =
                new KekropPlainClassBuilder()
                        .withQName(binaryName)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withMethod(method)
                        .build();

        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("an anonymous-class body");
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    private static KekropClass<?> anonymousBody(String qName) {
        return new KekropPlainClassBuilder()
                .withQName(qName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .build();
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }
}
