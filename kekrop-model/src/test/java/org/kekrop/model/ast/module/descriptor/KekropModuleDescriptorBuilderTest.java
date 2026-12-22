package org.kekrop.model.ast.module.descriptor;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.module.export.KekropExportBuilder;
import org.kekrop.model.ast.module.requirement.KekropRequirementBuilder;

@DisplayName("KekropModuleDescriptorBuilder Tests")
class KekropModuleDescriptorBuilderTest {

    @Test
    @DisplayName("Should build an empty closed descriptor by default")
    void shouldBuildEmpty() {
        KekropModuleDescriptor descriptor = new KekropModuleDescriptorBuilder().build();

        assertThat(descriptor.isOpen()).isFalse();
        assertThat(descriptor.getRequires()).isEmpty();
        assertThat(descriptor.getExports()).isEmpty();
        assertThat(descriptor.getOpens()).isEmpty();
        assertThat(descriptor.getUses()).isEmpty();
        assertThat(descriptor.getProvides()).isEmpty();
    }

    @Test
    @DisplayName("Should accumulate requires, exports and uses directives")
    void shouldBuildWithDirectives() throws KekropStructureException {
        KekropModuleDescriptor descriptor =
                new KekropModuleDescriptorBuilder()
                        .withOpen(true)
                        .withRequire(
                                new KekropRequirementBuilder().withModuleName("java.base").build())
                        .withExport(
                                new KekropExportBuilder()
                                        .withPackageName("com.example.api")
                                        .build())
                        .withUse("com.example.Service")
                        .build();

        assertThat(descriptor.isOpen()).isTrue();
        assertThat(descriptor.getRequires().size()).isEqualTo(1);
        assertThat(descriptor.getExports().size()).isEqualTo(1);
        assertThat(descriptor.getUses().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should not let continued builder use mutate an already-built descriptor")
    void shouldNotLeakBuilderState() throws KekropStructureException {
        KekropModuleDescriptorBuilder builder =
                new KekropModuleDescriptorBuilder()
                        .withRequire(
                                new KekropRequirementBuilder().withModuleName("java.base").build());

        KekropModuleDescriptor first = builder.build();
        builder.withRequire(new KekropRequirementBuilder().withModuleName("java.sql").build());

        assertThat(first.getRequires().size()).isEqualTo(1);
    }
}
