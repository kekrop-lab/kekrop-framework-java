package org.kekrop.model.ast.module.module;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.module.descriptor.KekropModuleDescriptor;
import org.kekrop.model.ast.module.descriptor.KekropModuleDescriptorBuilder;

@DisplayName("KekropModuleBuilder Tests")
class KekropModuleBuilderTest {

    private static KekropModuleDescriptor descriptor() {
        return new KekropModuleDescriptorBuilder().build();
    }

    @Test
    @DisplayName("Should build a module with name and descriptor")
    void shouldBuildComplete() throws KekropStructureException {
        KekropModuleDescriptor descriptor = descriptor();

        KekropModule module =
                new KekropModuleBuilder()
                        .withName("com.example")
                        .withDescriptor(descriptor)
                        .build();

        assertThat(module.getName()).isEqualTo("com.example");
        assertThat(module.getDescriptor()).isSameAs(descriptor);
    }

    @Test
    @DisplayName("Should throw when the name is missing")
    void shouldRejectMissingName() {
        assertThatThrownBy(() -> new KekropModuleBuilder().withDescriptor(descriptor()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Module name is not set");
    }

    @Test
    @DisplayName("Should throw when the descriptor is missing")
    void shouldRejectMissingDescriptor() {
        assertThatThrownBy(() -> new KekropModuleBuilder().withName("com.example").build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Module descriptor is not set");
    }
}
