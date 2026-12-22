package org.kekrop.model.ast.field.methodparam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropMethodParameterBuilder Tests")
class KekropMethodParameterBuilderTest {

    private static KekropSimpleType intType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    }

    @Test
    @DisplayName("Should build a method parameter with name and type")
    void shouldBuildComplete() throws KekropStructureException {
        KekropMethodParameter parameter =
                new KekropMethodParameterBuilder("value", intType()).build();

        assertThat(parameter.getName()).isEqualTo("value");
        assertThat(parameter.getType()).isEqualTo(intType());
    }

    @Test
    @DisplayName("Should reject an invalid identifier")
    void shouldRejectInvalidName() {
        assertThatThrownBy(() -> new KekropMethodParameterBuilder().withName("bad-name"))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid identifier");
    }

    @Test
    @DisplayName("Should throw when the type is never set")
    void shouldRejectMissingType() {
        assertThatThrownBy(() -> new KekropMethodParameterBuilder("value").build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Field type must be set");
    }

    @Test
    @DisplayName("Should reject a STATIC method parameter")
    void shouldRejectStatic() {
        assertThatThrownBy(() ->
                        new KekropMethodParameterBuilder("value", intType())
                                .withModifier(KekropModifier.STATIC)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("cannot be STATIC");
    }

    @Test
    @DisplayName("Should reject setting an access level on a method parameter")
    void shouldRejectAccessLevel() {
        assertThatThrownBy(() ->
                        new KekropMethodParameterBuilder("value", intType())
                                .withAccessLevel(AccessLevel.PUBLIC))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("do not have an access level");
    }
}
