package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.kekrop.maven.UnprocessedFixtures.MARKER_PATH;
import static org.kekrop.maven.UnprocessedFixtures.artifact;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.apache.maven.plugin.MojoExecutionException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The marker the two generation goals leave in the output they processed. */
@DisplayName("generate / generate-test: processed marker")
class ProcessedMarkerTest {

    private static final byte[] MARKER = "processed=true\n".getBytes(StandardCharsets.UTF_8);

    private UnprocessedFixtures fixtures;

    @BeforeEach
    void createFixtures(@TempDir @NotNull Path directory) {
        fixtures = new UnprocessedFixtures(directory);
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-1
    @Test
    @DisplayName("generate marks its output although it wove nothing, identically on a rerun")
    void generateMarksItsOutput() throws IOException, MojoExecutionException {
        var module = fixtures.module();
        Files.createDirectories(module.classes());

        module.generate();
        byte[] first = read(module.classes().resolve(MARKER_PATH));
        module.generate();
        byte[] second = read(module.classes().resolve(MARKER_PATH));

        assertThat(first).isEqualTo(MARKER);
        assertThat(second).isEqualTo(MARKER);
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-1
    @Test
    @DisplayName("a failed pass writes no marker")
    void failedPassWritesNoMarker() throws IOException {
        var module = fixtures.module();
        Path output = Files.createDirectories(module.classes());
        Files.writeString(output.resolve("Garbage.class"), "not a class");

        Throwable thrown = catchThrowable(module::generate);

        assertThat(thrown).isInstanceOf(MojoExecutionException.class);
        assertThat(output.resolve(MARKER_PATH)).doesNotExist();
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-2
    @Test
    @DisplayName("generate-test marks the test output only, identically on a rerun")
    void generateTestMarksTheTestOutput() throws IOException, MojoExecutionException {
        var module = fixtures.module();
        Files.createDirectories(module.classes());
        Files.createDirectories(module.testClasses());

        module.generateTest(false);
        module.generateTest(false);

        assertThat(read(module.testClasses().resolve(MARKER_PATH))).isEqualTo(MARKER);
        assertThat(module.classes().resolve(MARKER_PATH)).doesNotExist();
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-2
    @Test
    @DisplayName("a skipped or absent test output gets no marker")
    void skippedOrAbsentTestOutputGetsNoMarker() throws IOException, MojoExecutionException {
        var module = fixtures.module();

        module.generateTest(false);
        boolean createdWhenAbsent = Files.exists(module.testClasses());
        Files.createDirectories(module.testClasses());
        module.generateTest(true);

        assertThat(createdWhenAbsent).isFalse();
        assertThat(module.testClasses().resolve(MARKER_PATH)).doesNotExist();
    }

    // Pins MAVEN-PLUGIN-UNPROCESSED-3
    @Test
    @DisplayName("generate-test makes no dependency check")
    void generateTestMakesNoCheck() throws IOException {
        Path forgotten =
                fixtures.compile(
                        "forgotten",
                        Map.of(
                                "fx.lib.Marked",
                                "package fx.lib; @org.kekrop.api.KekropTrigger "
                                        + "public @interface Marked {}",
                                "fx.lib.Color",
                                "package fx.lib; @Marked public class Color {}"));
        var module = fixtures.module(artifact("forgotten", forgotten, "compile"));
        Files.createDirectories(module.testClasses());

        assertThatCode(() -> module.generateTest(false)).doesNotThrowAnyException();
    }

    private static byte[] read(@NotNull Path marker) throws IOException {
        assertThat(marker).isRegularFile();
        return Files.readAllBytes(marker);
    }
}
