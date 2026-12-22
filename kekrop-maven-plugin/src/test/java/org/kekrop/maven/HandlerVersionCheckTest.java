package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.Map;
import org.apache.maven.plugin.MojoExecutionException;
import org.junit.jupiter.api.Test;

/** Pins MAVEN-PLUGIN-DISCOVERY-17 and MAVEN-PLUGIN-DISCOVERY-18 on the comparison itself. */
class HandlerVersionCheckTest {

    private static final Path JAR = Path.of("lib-x.jar");

    @Test
    void matchingKekropVersionPasses() {
        Map<HandlerCoordinates, Path> scanned =
                Map.of(
                        new HandlerCoordinates(
                                "org.kekrop.framework", "kekrop-database-handler", "1.2.3"),
                        JAR);

        assertThatCode(() -> HandlerVersionCheck.verify(scanned, "1.2.3"))
                .doesNotThrowAnyException();
    }

    @Test
    void mismatchedKekropVersionFailsNamingJarHandlerAndPluginVersion() {
        Map<HandlerCoordinates, Path> scanned =
                Map.of(
                        new HandlerCoordinates(
                                "org.kekrop.framework", "kekrop-database-handler", "0.0.1"),
                        JAR);

        assertThatThrownBy(() -> HandlerVersionCheck.verify(scanned, "1.2.3"))
                .isInstanceOf(MojoExecutionException.class)
                .satisfies(e ->
                        assertThat(e.getMessage())
                                .startsWith("Kekrop version mismatch")
                                .contains("lib-x.jar")
                                .contains("org.kekrop.framework:kekrop-database-handler:0.0.1")
                                .contains("1.2.3")
                                .containsIgnoringCase("align"));
    }

    @Test
    void foreignGroupIdIsNeverCompared() {
        Map<HandlerCoordinates, Path> scanned =
                Map.of(new HandlerCoordinates("com.acme", "acme-handler", "0.0.1"), JAR);

        assertThatCode(() -> HandlerVersionCheck.verify(scanned, "1.2.3"))
                .doesNotThrowAnyException();
    }

    @Test
    void pluginVersionIsStampedAndResolved() {
        assertThat(KekropPluginVersion.get()).isNotBlank().doesNotContain("${");
    }
}
