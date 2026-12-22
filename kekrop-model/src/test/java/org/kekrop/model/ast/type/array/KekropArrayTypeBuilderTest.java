package org.kekrop.model.ast.type.array;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropArrayTypeBuilder Tests")
class KekropArrayTypeBuilderTest {

    private static KekropType intType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    }

    @Test
    @DisplayName("Should build an array type carrying its element type")
    void shouldBuildWithElementType() {
        KekropType element = intType();

        KekropArrayType arrayType = new KekropArrayTypeBuilder().withType(element).build();

        assertThat(arrayType.getType()).isSameAs(element);
    }

    @Test
    @DisplayName("Should throw NullPointerException when the element type is never set")
    void shouldRejectMissingType() {
        assertThatThrownBy(() -> new KekropArrayTypeBuilder().build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("Type must not be null");
    }
}
