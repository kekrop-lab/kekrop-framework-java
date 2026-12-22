package org.kekrop.reference;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Dependency-direction guard, same shape as {@code kekrop-database}'s: {@code kekrop-reference} ships
 * into the app, so the codegen modules and raw ASM must never appear on its resolved classpath
 * ({@code FRAMEWORK-DISCOVERY-4}). {@code kekrop-database} is forbidden too: its api jar ships
 * the descriptor that makes the plugin auto-resolve {@code kekrop-database-handler} into every build that
 * has it on the classpath, and paging now comes from the dependency-free {@code kekrop-paging}.
 */
@DisplayName("kekrop-reference dependency-direction guard")
class DependencyDirectionGuardTest {

    private static final List<String> FORBIDDEN_MARKERS =
            List.of(
                    "kekrop-bytecode",
                    "kekrop-engine",
                    "kekrop-model",
                    "kekrop-database",
                    "org/ow2/asm");

    // Pins REFERENCE-STRUCTURE-2
    @Test
    @DisplayName(
            "the resolved test classpath carries no kekrop-bytecode/-engine/-model/-database or ObjectWeb ASM entry")
    void classpathCarriesNoCodegenOrAsmDependency() {
        String classpath = System.getProperty("java.class.path", "");

        List<String> offenders =
                Arrays.stream(classpath.split(File.pathSeparator))
                        .map(entry -> entry.replace('\\', '/').toLowerCase(Locale.ROOT))
                        .filter(entry -> FORBIDDEN_MARKERS.stream().anyMatch(entry::contains))
                        .toList();

        assertThat(offenders)
                .as(
                        "kekrop-reference must never depend, directly or transitively, on codegen, ASM or kekrop-database")
                .isEmpty();
    }
}
