package org.kekrop.model.ast.module.opening;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;

@DisplayName("KekropOpeningBuilder Tests")
class KekropOpeningBuilderTest {

    @Test
    @DisplayName("Should build a qualified opening to specific modules")
    void shouldBuildQualified() throws KekropStructureException {
        KekropOpening opening =
                new KekropOpeningBuilder()
                        .withPackageName("com.example.internal")
                        .withToModule("com.client")
                        .build();

        assertThat(opening.getPackageName()).isEqualTo("com.example.internal");
        assertThat(opening.getToModules().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should throw when the package name is missing")
    void shouldRejectMissingPackageName() {
        assertThatThrownBy(() -> new KekropOpeningBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("packageName must not be null");
    }
}
