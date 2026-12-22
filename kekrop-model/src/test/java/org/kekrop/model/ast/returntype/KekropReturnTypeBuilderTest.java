package org.kekrop.model.ast.returntype;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("KekropReturnTypeBuilder Tests")
class KekropReturnTypeBuilderTest {

    private static KekropType voidType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.VOID).build();
    }

    @Test
    @DisplayName("Should build a return type from the convenience constructor")
    void shouldBuildFromConstructor() {
        KekropType type = voidType();

        KekropReturnType returnType = new KekropReturnTypeBuilder(type).build();

        assertThat(returnType.getType()).isSameAs(type);
    }

    @Test
    @DisplayName("Should build a return type via the fluent setter")
    void shouldBuildViaSetter() {
        KekropType type = voidType();

        KekropReturnType returnType = new KekropReturnTypeBuilder().withType(type).build();

        assertThat(returnType.getType()).isSameAs(type);
        assertThat(returnType.getAnnotationMap().isEmpty()).isTrue();
    }
}
