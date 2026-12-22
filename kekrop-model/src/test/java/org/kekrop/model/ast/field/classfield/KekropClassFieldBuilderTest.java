package org.kekrop.model.ast.field.classfield;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropClassFieldBuilder Tests")
class KekropClassFieldBuilderTest {

    @Test
    @DisplayName("Should build simple field with valid properties")
    void shouldBuildSimpleField() throws KekropStructureException {
        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        KekropClassField field =
                new KekropClassFieldBuilder()
                        .withName("myField")
                        .withType(intType)
                        .withModifier(KekropModifier.FINAL)
                        .build();

        assertThat(field.getName()).isEqualTo("myField");
        assertThat(field.getType()).isEqualTo(intType);
        assertThat(field.getModifierList().contains(KekropModifier.FINAL)).isTrue();
    }

    @Test
    @DisplayName("Should throw KekropStructureException for invalid field name")
    void shouldThrowExceptionForInvalidName() {
        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        assertThatThrownBy(() ->
                        new KekropClassFieldBuilder()
                                .withName("invalid-name")
                                .withType(intType)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid identifier");
    }

    @Test
    @DisplayName("Should throw KekropStructureException for ABSTRACT field")
    void shouldThrowExceptionForAbstractField() {
        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        assertThatThrownBy(() ->
                        new KekropClassFieldBuilder()
                                .withName("myField")
                                .withType(intType)
                                .withModifier(KekropModifier.ABSTRACT)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("cannot be ABSTRACT");
    }

    @Test
    @DisplayName("Should ensure model immutability")
    void shouldEnsureImmutability() throws KekropStructureException {
        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        KekropClassFieldBuilder builder = new KekropClassFieldBuilder("myField", intType);

        KekropClassField field1 = builder.build();

        builder.withModifier(KekropModifier.STATIC);
        KekropClassField field2 = builder.build();

        assertThat(field1.getModifierList().contains(KekropModifier.STATIC)).isFalse();
        assertThat(field2.getModifierList().contains(KekropModifier.STATIC)).isTrue();
    }
}
