package org.kekrop.database.postgres;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Dependency-direction guard (Bucket-A sweep, fact {@code DATABASE-POSTGRES-STRUCTURE-1}):
 * {@code kekrop-database-postgres} is the first {@code Dialect} implementation and MUST NEVER gain
 * {@code kekrop-bytecode}/{@code kekrop-engine}/{@code kekrop-model} or the raw ObjectWeb ASM library on its
 * resolved classpath — codegen/ASM must never leak into the app runtime ({@code FRAMEWORK-DISCOVERY-4}).
 * The module's {@code pom.xml} already enforces this at compile time (none of those artifacts are
 * declared dependencies, so a source file importing from them would not even compile), but that fact
 * was never pinned as a green, machine-checked test anywhere in the quad — this closes that gap by
 * asserting it against the REAL resolved classpath at test time, so a future accidental (possibly
 * transitive) dependency addition fails a test before a single line of code ever references it.
 */
@DisplayName("kekrop-database-postgres dependency-direction guard")
class DependencyDirectionGuardTest {

    /**
     * Lower-case, {@code /}-normalized substrings that must never appear in a classpath entry: the three
     * frozen codegen modules (matched whether present as a reactor {@code target/classes} directory or a
     * published jar) and the ObjectWeb ASM group path (matched via its Maven-repository layout, {@code
     * org/ow2/asm/...}) — the raw ASM library this feature must never touch even without going through
     * {@code kekrop-bytecode}.
     */
    private static final List<String> FORBIDDEN_MARKERS =
            List.of("kekrop-bytecode", "kekrop-engine", "kekrop-model", "org/ow2/asm");

    // Pins DATABASE-POSTGRES-STRUCTURE-7.
    @Test
    @DisplayName(
            "the resolved test classpath carries no kekrop-bytecode/-engine/-model or ObjectWeb ASM entry")
    void classpathCarriesNoCodegenOrAsmDependency() {
        String classpath = System.getProperty("java.class.path", "");
        List<String> entries = Arrays.asList(classpath.split(File.pathSeparator));

        List<String> offenders =
                entries.stream()
                        .map(entry -> entry.replace('\\', '/').toLowerCase(Locale.ROOT))
                        .filter(entry -> FORBIDDEN_MARKERS.stream().anyMatch(entry::contains))
                        .toList();

        assertThat(offenders)
                .as(
                        "kekrop-database-postgres must never depend, directly or transitively, on "
                                + "kekrop-bytecode/-engine/-model or the raw ObjectWeb ASM library — codegen/ASM must "
                                + "never leak into the app runtime (DATABASE-POSTGRES-STRUCTURE-1, FRAMEWORK-DISCOVERY-4)")
                .isEmpty();
    }
}
