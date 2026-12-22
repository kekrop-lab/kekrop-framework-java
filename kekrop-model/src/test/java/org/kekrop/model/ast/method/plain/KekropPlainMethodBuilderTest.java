package org.kekrop.model.ast.method.plain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropPlainMethodBuilder Tests")
class KekropPlainMethodBuilderTest {

    private static KekropClass<?> ownClass() throws KekropStructureException {
        return new KekropPlainClassBuilder().withQName("com.example.Owner").build();
    }

    private static KekropSimpleType voidType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.VOID).build();
    }

    @Test
    @DisplayName("Should build a plain method with name, return type, and owning class")
    void shouldBuildMinimalMethod() throws KekropStructureException {
        KekropPlainMethod method =
                new KekropPlainMethodBuilder()
                        .withName("doWork")
                        .withReturnType(voidType())
                        .withOwnClass(ownClass())
                        .build();

        assertThat(method.getName()).isEqualTo("doWork");
        assertThat(method.getOwnClass()).isNotNull();
    }

    @Test
    @DisplayName("Should reject an invalid method name")
    void shouldRejectInvalidName() {
        assertThatThrownBy(() -> new KekropPlainMethodBuilder().withName("bad-name"))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid method name");
    }

    @Test
    @DisplayName("Should throw when the name is never set")
    void shouldRejectMissingName() {
        assertThatThrownBy(() ->
                        new KekropPlainMethodBuilder()
                                .withReturnType(voidType())
                                .withOwnClass(ownClass())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("name is not set");
    }

    @Test
    @DisplayName("Should throw when the return type is never set")
    void shouldRejectMissingReturnType() {
        assertThatThrownBy(() ->
                        new KekropPlainMethodBuilder()
                                .withName("doWork")
                                .withOwnClass(ownClass())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("returnType is not set");
    }

    @Test
    @DisplayName("Should throw when the owning class is never set")
    void shouldRejectMissingOwnClass() {
        assertThatThrownBy(() ->
                        new KekropPlainMethodBuilder()
                                .withName("doWork")
                                .withReturnType(voidType())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("ownClass is not set");
    }

    @Test
    @DisplayName("Should reject a method that is both ABSTRACT and FINAL")
    void shouldRejectAbstractFinal() {
        assertThatThrownBy(() ->
                        new KekropPlainMethodBuilder()
                                .withName("doWork")
                                .withReturnType(voidType())
                                .withOwnClass(ownClass())
                                .withModifier(KekropModifier.ABSTRACT)
                                .withModifier(KekropModifier.FINAL)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("ABSTRACT and FINAL");
    }

    @Test
    @DisplayName("Should reject a method that is both ABSTRACT and STATIC")
    void shouldRejectAbstractStatic() {
        assertThatThrownBy(() ->
                        new KekropPlainMethodBuilder()
                                .withName("doWork")
                                .withReturnType(voidType())
                                .withOwnClass(ownClass())
                                .withModifier(KekropModifier.ABSTRACT)
                                .withModifier(KekropModifier.STATIC)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("ABSTRACT and STATIC");
    }

    @Test
    @DisplayName("Should reject an ABSTRACT method declared PRIVATE")
    void shouldRejectAbstractPrivate() {
        assertThatThrownBy(() ->
                        new KekropPlainMethodBuilder()
                                .withName("doWork")
                                .withReturnType(voidType())
                                .withOwnClass(ownClass())
                                .withAccessLevel(AccessLevel.PRIVATE)
                                .withModifier(KekropModifier.ABSTRACT)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("ABSTRACT and PRIVATE");
    }

    @Test
    @DisplayName("Should reject an ABSTRACT method that has a body")
    void shouldRejectAbstractWithBody() {
        assertThatThrownBy(() ->
                        new KekropPlainMethodBuilder()
                                .withName("doWork")
                                .withReturnType(voidType())
                                .withOwnClass(ownClass())
                                .withModifier(KekropModifier.ABSTRACT)
                                .withStatement(
                                        new ReturnStatementBuilder().withExpression(null).build())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("cannot have a body");
    }
}
