package org.kekrop.model.ast.module.requirement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;

@DisplayName("KekropRequirementBuilder Tests")
class KekropRequirementBuilderTest {

    @Test
    @DisplayName("Should build a transitive static requirement")
    void shouldBuildComplete() {
        KekropRequirement requirement =
                new KekropRequirementBuilder()
                        .withModuleName("java.base")
                        .withStatic(true)
                        .withTransitive(true)
                        .build();

        assertThat(requirement.getModuleName()).isEqualTo("java.base");
        assertThat(requirement.isStatic()).isTrue();
        assertThat(requirement.isTransitive()).isTrue();
    }

    @Test
    @DisplayName("Should default the static and transitive flags to false")
    void shouldDefaultFlags() {
        KekropRequirement requirement =
                new KekropRequirementBuilder().withModuleName("java.base").build();

        assertThat(requirement.isStatic()).isFalse();
        assertThat(requirement.isTransitive()).isFalse();
    }

    @Test
    @DisplayName("Should throw when the module name is missing")
    void shouldRejectMissingModuleName() {
        assertThatThrownBy(() -> new KekropRequirementBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("moduleName must not be null");
    }
}
