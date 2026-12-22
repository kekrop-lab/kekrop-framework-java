package org.kekrop.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.ServiceLoader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropModule;

@DisplayName("kekrop-scheduler structure")
class SchedulerStructureTest {

    // Pins: SCHEDULER-STRUCTURE-3
    @Test
    @DisplayName(
            "the hand-written services file registers KekropSchedulerModule and the lifecycle loader finds it")
    void moduleIsDiscoveredThroughTheServicesFile() throws Exception {
        try (InputStream file =
                KekropSchedulerModule.class.getResourceAsStream(
                        "/META-INF/services/org.kekrop.lifecycle.KekropModule")) {
            assertThat(file).isNotNull();
            assertThat(
                            new String(file.readAllBytes(), StandardCharsets.UTF_8)
                                    .lines()
                                    .map(String::strip)
                                    .toList())
                    .contains(KekropSchedulerModule.class.getName());
        }
        assertThat(
                        ServiceLoader.load(KekropModule.class).stream()
                                .map(provider -> provider.type().getName())
                                .toList())
                .contains(KekropSchedulerModule.class.getName());
    }

    // Pins: SCHEDULER-STRUCTURE-2
    @Test
    @DisplayName("the classpath carries no database, web, engine, asm or model module")
    void classpathCarriesNoForbiddenModule() {
        List<String> forbidden =
                List.of(
                        "kekrop-database",
                        "kekrop-web",
                        "kekrop-engine",
                        "kekrop-bytecode",
                        "kekrop-model",
                        "org/ow2/asm");
        List<String> offenders =
                Arrays.stream(System.getProperty("java.class.path", "").split(File.pathSeparator))
                        .map(entry -> entry.replace('\\', '/').toLowerCase(Locale.ROOT))
                        .filter(entry -> forbidden.stream().anyMatch(entry::contains))
                        .toList();

        assertThat(offenders).isEmpty();
    }
}
