package org.kekrop.it.loader.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * own end-to-end oracle for build-time half: {@code kekrop-maven-plugin}'s
 * {@code config-example} goal, run for real over this sandbox's own {@code app} module (wired in {@code
 * app/pom.xml}'s own {@code kekrop-config-example} execution, bound to the same {@code process-classes}
 * phase as {@code kekrop-generate}, so {@code target/kekrop.properties.example} already exists by the
 * time this failsafe suite runs).
 * <p>
 * This app's runtime classpath declares exactly two {@code kekrop-lifecycle} config-key descriptors —
 * {@code kekrop-database-core}'s {@code database.*} and {@code kekrop-monitor}'s {@code
 * monitor.*} (on the classpath because made {@code kekrop-monitor} a runtime
 * dependency of this module) — so this is also the standing end-to-end proof that the generated file
 * never carries a key belonging to a module this app does not depend on (e.g. {@code kekrop-web-core}'s
 * {@code web.*}, declared by a sibling descriptor elsewhere in this framework but never on this
 * classpath at all).
 */
class ConfigExampleFileIT {

    /** Matches exactly a module-grouping header line ({@code "# database"}), never a banner or key line. */
    private static final Pattern MODULE_HEADER = Pattern.compile("^# [a-z][a-z-]*$");

    /** Matches exactly a commented key-assignment line ({@code "#database.url=..."}), capturing the key. */
    private static final Pattern KEY_ASSIGNMENT = Pattern.compile("^#([a-z][a-z-]*\\.[a-zA-Z0-9-]+)=.*$");

    // Pins DATABASE-E2E-CONFIG-2
    @Test
    void theRigsBuildEmitsAnExampleFileCarryingOnlyDatabaseAndMonitorKeys() throws IOException {
        Path exampleFile = Path.of("target", "kekrop.properties.example");
        assertThat(exampleFile)
                .as("kekrop-maven-plugin's config-example goal must have run at process-classes, "
                        + "before this IT (app/pom.xml's own 'kekrop-config-example' execution)")
                .exists();

        List<String> lines = Files.readAllLines(exampleFile, StandardCharsets.UTF_8);

        List<String> moduleHeaders = lines.stream()
                .filter(line -> MODULE_HEADER.matcher(line).matches())
                .toList();
        assertThat(moduleHeaders)
                .as("grouped under exactly the modules actually on this app's runtime classpath - "
                        + "never a module this rig does not depend on")
                .containsExactlyInAnyOrder("# database", "# monitor");

        List<String> keys = lines.stream()
                .map(KEY_ASSIGNMENT::matcher)
                .filter(Matcher::matches)
                .map(matcher -> matcher.group(1))
                .toList();
        assertThat(keys)
                .as("every database.* key (including database.schema-changes) and every monitor.* key, "
                        + "and nothing else")
                .containsExactlyInAnyOrder(
                        "database.url", "database.user", "database.password", "database.dialect",
                        "database.name", "database.table-name-prefix", "database.pool-size",
                        "database.schema-drop-orphans", "database.schema-changes",
                        "monitor.enabled", "monitor.port", "monitor.check-timeout-seconds");

        String content = String.join("\n", lines);
        assertThat(content)
                .as("a secret key's real compiled-in default must never appear, not even as a placeholder")
                .contains("#database.url=\n")
                .contains("#database.password=\n");
        assertThat(content)
                .as("every non-secret default appears verbatim")
                .contains("#database.schema-changes=strict")
                .contains("#monitor.port=8081")
                .contains("#monitor.enabled=true")
                .contains("#monitor.check-timeout-seconds=2");
    }
}
