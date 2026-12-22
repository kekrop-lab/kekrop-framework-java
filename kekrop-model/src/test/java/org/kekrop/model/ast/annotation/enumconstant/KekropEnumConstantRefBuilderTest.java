package org.kekrop.model.ast.annotation.enumconstant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

@DisplayName("KekropEnumConstantRefBuilder Tests")
class KekropEnumConstantRefBuilderTest {

    private static KekropComplexType enumType() {
        return new KekropComplexTypeBuilder().withQName("com.example.Direction").build();
    }

    @Test
    @DisplayName("Should build an enum constant with a valid constant name")
    void shouldBuildWithValidConstantName() {
        KekropComplexType type = enumType();

        KekropEnumConstantRef constant =
                new KekropEnumConstantRefBuilder()
                        .withEnumType(type)
                        .withConstantName("NORTH")
                        .build();

        assertThat(constant).isNotNull();
        assertThat(constant.getEnumType()).isSameAs(type);
        assertThat(constant.getConstantName()).isEqualTo("NORTH");
    }

    // Pins MODEL-BUILDERS-4, MODEL-BUILDERS-8
    @Test
    @DisplayName("Should reject a constant name that contains illegal characters")
    void shouldRejectConstantNameWithIllegalCharacters() {
        assertThatThrownBy(() ->
                        new KekropEnumConstantRefBuilder()
                                .withEnumType(enumType())
                                .withConstantName("not a name")
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid enum constant name: not a name");
    }

    // Pins MODEL-BUILDERS-4, MODEL-BUILDERS-8
    @Test
    @DisplayName("Should reject a constant name that starts with a digit")
    void shouldRejectConstantNameStartingWithDigit() {
        assertThatThrownBy(() ->
                        new KekropEnumConstantRefBuilder()
                                .withEnumType(enumType())
                                .withConstantName("123")
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid enum constant name: 123");
    }

    @Test
    @DisplayName("MODEL-BUILDERS-4: build rejects an unset enum type")
    void shouldRejectUnsetEnumType() {
        assertThatThrownBy(
                        () -> new KekropEnumConstantRefBuilder().withConstantName("NORTH").build())
                .isInstanceOf(KekropStructureException.class);
    }

    @Test
    @DisplayName("MODEL-BUILDERS-4: build rejects an unset constant name")
    void shouldRejectUnsetConstantName() {
        assertThatThrownBy(
                        () -> new KekropEnumConstantRefBuilder().withEnumType(enumType()).build())
                .isInstanceOf(KekropStructureException.class);
    }
}
