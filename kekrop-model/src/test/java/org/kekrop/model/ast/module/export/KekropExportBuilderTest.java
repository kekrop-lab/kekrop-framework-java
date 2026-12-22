package org.kekrop.model.ast.module.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.collection.list.KekropGenericList;

@DisplayName("KekropExportBuilder Tests")
class KekropExportBuilderTest {

    @Test
    @DisplayName("Should build an unqualified export")
    void shouldBuildUnqualified() throws KekropStructureException {
        KekropExport export = new KekropExportBuilder().withPackageName("com.example.api").build();

        assertThat(export.getPackageName()).isEqualTo("com.example.api");
        assertThat(export.getToModules()).isEmpty();
    }

    @Test
    @DisplayName("Should build a qualified export to specific modules")
    void shouldBuildQualified() throws KekropStructureException {
        KekropExport export =
                new KekropExportBuilder()
                        .withPackageName("com.example.api")
                        .withToModule("com.client")
                        .build();

        assertThat(export.getToModules().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should throw when the package name is missing")
    void shouldRejectMissingPackageName() {
        assertThatThrownBy(() -> new KekropExportBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("packageName must not be null");
    }

    @Test
    @DisplayName("Should seal the target-module list against a downcast-and-mutate")
    void shouldSealToModules() throws KekropStructureException {
        KekropExport export =
                new KekropExportBuilder()
                        .withPackageName("com.example.api")
                        .withToModule("com.client")
                        .build();

        KekropGenericList<String> toModules = (KekropGenericList<String>) export.getToModules();

        assertThat(toModules.isReadOnly()).isTrue();
        assertThatThrownBy(() -> toModules.add("com.other"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }
}
