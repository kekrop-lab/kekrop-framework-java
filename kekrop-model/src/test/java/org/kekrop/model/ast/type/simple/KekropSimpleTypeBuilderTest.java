package org.kekrop.model.ast.type.simple;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("KekropSimpleTypeBuilder Tests")
class KekropSimpleTypeBuilderTest {

    @Test
    @DisplayName("Should build a simple type carrying its primitive kind")
    void shouldBuildWithType() {
        KekropSimpleType type =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();

        assertThat(type.is(KekropSimpleType.SimpleTypeEnum.INT)).isTrue();
        assertThat(type.getName()).isEqualTo("int");
        assertThat(type.getAnnotationMap().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("Should throw NullPointerException when the type is never set")
    void shouldRejectMissingType() {
        assertThatThrownBy(() -> new KekropSimpleTypeBuilder().build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("Type must not be null");
    }
}
