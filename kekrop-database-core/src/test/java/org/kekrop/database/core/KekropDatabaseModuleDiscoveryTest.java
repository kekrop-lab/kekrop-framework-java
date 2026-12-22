package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropModule;

/**
 * Pins DATABASE-CORE-MODULE-2: the module is discovered through a hand-written
 * {@code META-INF/services/org.kekrop.lifecycle.KekropModule} file listing {@link KekropDatabaseModule}.
 */
@DisplayName("KekropDatabaseModule service discovery")
class KekropDatabaseModuleDiscoveryTest {

    @Test
    @DisplayName("the services file lists exactly org.kekrop.database.core.KekropDatabaseModule")
    void servicesFileListsTheModuleAsItsOnlyProvider() throws IOException {
        String text;
        try (InputStream in =
                KekropDatabaseModule.class
                        .getClassLoader()
                        .getResourceAsStream(
                                "META-INF/services/org.kekrop.lifecycle.KekropModule")) {
            assertThat(in).as("the module's own services file").isNotNull();
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        List<String> providers =
                text.lines()
                        .map(String::strip)
                        .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                        .toList();

        assertThat(providers).containsExactly("org.kekrop.database.core.KekropDatabaseModule");
    }

    @Test
    @DisplayName("ServiceLoader finds the module and its id is kekrop-database")
    void serviceLoaderFindsTheModuleWithItsId() {
        List<KekropModule> found = new ArrayList<>();
        ServiceLoader.load(KekropModule.class, KekropDatabaseModule.class.getClassLoader())
                .forEach(found::add);

        assertThat(found).hasAtLeastOneElementOfType(KekropDatabaseModule.class);
        assertThat(found)
                .filteredOn(module -> module instanceof KekropDatabaseModule)
                .singleElement()
                .extracting(KekropModule::id)
                .isEqualTo("kekrop-database")
                .isEqualTo(KekropDatabaseModule.ID);
    }
}
