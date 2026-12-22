package org.kekrop.model.ast.typeparam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;

@DisplayName("KekropTypeParameterBuilder Tests")
class KekropTypeParameterBuilderTest {

    @Test
    @DisplayName("Should build an unbounded type parameter")
    void shouldBuildUnbounded() {
        KekropTypeParameter parameter = new KekropTypeParameterBuilder().withName("T").build();

        assertThat(parameter.getName()).isEqualTo("T");
        assertThat(parameter.getBounds()).isEmpty();
    }

    @Test
    @DisplayName("Should build a bounded type parameter")
    void shouldBuildWithBound() {
        KekropTypeArgument bound =
                new KekropTypeArgumentBuilder(
                                new KekropComplexTypeBuilder()
                                        .withQName("java.lang.Number")
                                        .build())
                        .build();

        KekropTypeParameter parameter =
                new KekropTypeParameterBuilder().withName("N").withBound(bound).build();

        assertThat(parameter.getBounds().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should reject an invalid identifier per JLS 3.8")
    void shouldRejectInvalidName() {
        assertThatThrownBy(() -> new KekropTypeParameterBuilder().withName("1Bad").build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid type parameter name");
    }

    @Test
    @DisplayName("Should reject a null name")
    void shouldRejectNullName() {
        assertThatThrownBy(() -> new KekropTypeParameterBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid type parameter name");
    }
}
