package org.kekrop.model.ast.type.variable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

@DisplayName("KekropTypeVariableBuilder Tests")
class KekropTypeVariableBuilderTest {

    private static KekropTypeParameter parameter() {
        return new KekropTypeParameterBuilder().withName("T").build();
    }

    @Test
    @DisplayName("Should build a type variable carrying its declaring parameter")
    void shouldBuildWithParameter() {
        KekropTypeParameter parameter = parameter();

        KekropTypeVariable variable =
                new KekropTypeVariableBuilder().withParameter(parameter).build();

        assertThat(variable.getParameter()).isSameAs(parameter);
    }

    @Test
    @DisplayName("Should throw NullPointerException when the parameter is never set")
    void shouldRejectMissingParameter() {
        assertThatThrownBy(() -> new KekropTypeVariableBuilder().build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("Type parameter must not be null");
    }
}
