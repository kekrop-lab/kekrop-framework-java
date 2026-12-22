package org.kekrop.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The module's own build runs the plugin, so its compiled output carries the processed marker. */
@DisplayName("kekrop-mail: processed marker")
class KekropMailProcessedMarkerTest {

    // Pins MAVEN-PLUGIN-UNPROCESSED-1
    @Test
    @DisplayName("the compiled output of the module carries the processed marker")
    void compiledOutputCarriesTheMarker() throws IOException, URISyntaxException {
        Path output =
                Path.of(
                        KekropMail.class
                                .getProtectionDomain()
                                .getCodeSource()
                                .getLocation()
                                .toURI());

        Path marker = output.resolve("META-INF/kekrop/processed.properties");

        assertThat(marker).isRegularFile().hasContent("processed=true");
    }
}
