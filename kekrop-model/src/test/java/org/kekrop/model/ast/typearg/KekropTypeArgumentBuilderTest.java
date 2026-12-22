package org.kekrop.model.ast.typearg;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

@DisplayName("KekropTypeArgumentBuilder Tests")
class KekropTypeArgumentBuilderTest {

    private static KekropType stringType() {
        return new KekropComplexTypeBuilder().withQName("java.lang.String").build();
    }

    @Test
    @DisplayName("Should build a type argument carrying its type")
    void shouldBuildWithType() {
        KekropType type = stringType();

        KekropTypeArgument argument = new KekropTypeArgumentBuilder().withType(type).build();

        assertThat(argument.getType()).isSameAs(type);
    }

    @Test
    @DisplayName("Should build a type argument from the convenience constructor")
    void shouldBuildFromConstructor() {
        KekropType type = stringType();

        KekropTypeArgument argument = new KekropTypeArgumentBuilder(type).build();

        assertThat(argument.getType()).isSameAs(type);
    }

    @Test
    @DisplayName("Should throw when the type is never set")
    void shouldRejectMissingType() {
        assertThatThrownBy(() -> new KekropTypeArgumentBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Type must be set");
    }
}
