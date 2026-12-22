package org.kekrop.model.ast.field.localvar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropLocalVariableBuilder Tests")
class KekropLocalVariableBuilderTest {

    private static KekropSimpleType intType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    }

    @Test
    @DisplayName("Should build a local variable with a valid name and type")
    void shouldBuildWithNameAndType() throws KekropStructureException {
        KekropSimpleType type = intType();

        KekropLocalVariable variable =
                new KekropLocalVariableBuilder().withName("counter").withType(type).build();

        assertThat(variable.getName()).isEqualTo("counter");
        assertThat(variable.getType()).isEqualTo(type);
    }

    @Test
    @DisplayName("Should throw KekropStructureException for an invalid identifier")
    void shouldRejectInvalidName() {
        assertThatThrownBy(() ->
                        new KekropLocalVariableBuilder()
                                .withName("bad-name")
                                .withType(intType())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid identifier");
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the name is never set")
    void shouldRejectMissingName() {
        assertThatThrownBy(() -> new KekropLocalVariableBuilder().withType(intType()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("must have a name");
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the type is never set")
    void shouldRejectMissingType() {
        assertThatThrownBy(() -> new KekropLocalVariableBuilder().withName("counter").build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("must have a type");
    }

    @Test
    @DisplayName("Should reject a STATIC local variable")
    void shouldRejectStaticModifier() {
        assertThatThrownBy(() ->
                        new KekropLocalVariableBuilder()
                                .withName("counter")
                                .withType(intType())
                                .withModifier(KekropModifier.STATIC)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("cannot be STATIC");
    }

    @Test
    @DisplayName("Should reject an ABSTRACT local variable")
    void shouldRejectAbstractModifier() {
        assertThatThrownBy(() ->
                        new KekropLocalVariableBuilder()
                                .withName("counter")
                                .withType(intType())
                                .withModifier(KekropModifier.ABSTRACT)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("cannot be ABSTRACT");
    }

    @Test
    @DisplayName("Should reject setting an access level on a local variable")
    void shouldRejectAccessLevel() {
        assertThatThrownBy(() ->
                        new KekropLocalVariableBuilder("counter")
                                .withAccessLevel(AccessLevel.PUBLIC))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("do not have an access level");
    }

    @Test
    @DisplayName("Should keep already-built variables immutable against later builder mutation")
    void shouldEnsureImmutability() throws KekropStructureException {
        KekropLocalVariableBuilder builder = new KekropLocalVariableBuilder("counter", intType());

        KekropLocalVariable first = builder.build();

        builder.withModifier(KekropModifier.FINAL);
        KekropLocalVariable second = builder.build();

        assertThat(first.getModifierList().contains(KekropModifier.FINAL)).isFalse();
        assertThat(second.getModifierList().contains(KekropModifier.FINAL)).isTrue();
    }
}
