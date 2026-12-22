package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.ahead.OutputsHandler;
import org.kekrop.engine.ahead.OutputsTarget;

/**
 * A run stopped before one of its writes, through {@link WriteListener}: what the file held before is
 * still the engine's own output to the next run, and so is what the run wrote before it stopped.
 */
@DisplayName("a run stopped before a write")
class KekropEngineWriteAheadTest {

    @Test
    @DisplayName("the listener is told of each write, with the bytes, before the file changes")
    void theListenerIsToldBeforeEachWrite(@TempDir Path dir) throws Exception {
        Path classes = prepare(dir, "one");
        List<String> told = new ArrayList<>();

        run(
                classes,
                dir,
                (file, content) -> {
                    assertThat(file).doesNotExist();
                    told.add(dir.relativize(file).toString().replace('\\', '/'));
                });

        assertThat(told)
                .containsExactly(
                        "target/classes/" + companionPath(),
                        "target/classes/" + OutputsHandler.RESOURCE,
                        "target/kekrop/" + OutputsHandler.ARTIFACT);
    }

    // Pins ENGINE-MANIFEST-4.
    @Test
    @DisplayName("the former bytes of a created class stay recognized until it is written")
    void formerBytesOfACreatedClassStayRecognized(@TempDir Path dir) throws Exception {
        Path classes = prepare(dir, "1");
        run(classes, dir, (file, content) -> {});
        Path companion = classes.resolve(companionPath());
        byte[] former = Files.readAllBytes(companion);
        input(classes, "2");
        stopBefore(classes, dir, companionPath());
        assertThat(companion).hasBinaryContent(former);

        run(classes, dir, (file, content) -> {});

        assertThat(Files.readAllBytes(companion)).isNotEqualTo(former);
    }

    // Pins ENGINE-MANIFEST-4.
    @Test
    @DisplayName("the former bytes of a resource stay recognized until it is written")
    void formerBytesOfAResourceStayRecognized(@TempDir Path dir) throws Exception {
        Path classes = prepare(dir, "one");
        run(classes, dir, (file, content) -> {});
        input(classes, "two");
        stopBefore(classes, dir, OutputsHandler.RESOURCE);
        Path resource = classes.resolve(OutputsHandler.RESOURCE);
        assertThat(resource).hasContent("one");

        run(classes, dir, (file, content) -> {});

        assertThat(resource).hasContent("two");
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "an output written by a run that stopped later does not stand in the next run's way")
    void outputsWrittenBeforeTheStopAreRecognized(@TempDir Path dir) throws Exception {
        Path classes = prepare(dir, "1");
        stopBefore(classes, dir, OutputsHandler.RESOURCE);
        assertThat(classes.resolve(companionPath())).exists();
        input(classes, "2");

        run(classes, dir, (file, content) -> {});

        assertThat(classes.resolve(OutputsHandler.RESOURCE)).hasContent("2");
    }

    @Test
    @DisplayName("a stopped run leaves no staging file")
    void aStoppedRunLeavesNoStagingFile(@TempDir Path dir) throws Exception {
        Path classes = prepare(dir, "1");
        stopBefore(classes, dir, OutputsHandler.RESOURCE);

        try (Stream<Path> files = Files.walk(dir)) {
            assertThat(files.map(file -> file.getFileName().toString()))
                    .noneMatch(name -> name.endsWith(".tmp"));
        }
    }

    @Test
    @DisplayName("a target that cannot be replaced fails the write, naming it, and stays as it was")
    void aTargetThatCannotBeReplacedIsNamed(@TempDir Path dir) throws IOException {
        Path target = dir.resolve("occupied");
        Path inside = Files.createDirectories(target).resolve("inside");
        Files.writeString(inside, "kept", StandardCharsets.UTF_8);
        Path staging = dir.resolve("staging");

        assertThatThrownBy(() -> new FileReplacement(staging).replace(target, new byte[] {1}))
                .isInstanceOf(IOException.class)
                .hasMessageContaining(target.toString());

        assertThat(inside).hasContent("kept");
        assertThat(staging).doesNotExist();
    }

    @Test
    @DisplayName("an input without a write listener object is refused")
    @SuppressWarnings("DataFlowIssue") // the null is the input under test
    void aNullListenerIsRefused(@TempDir Path dir) {
        assertThatThrownBy(() -> new EngineInput(dir, getClass().getClassLoader(), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("writeListener");
    }

    // Pins ENGINE-MANIFEST-10.
    @Test
    @DisplayName("a manifest line cut inside a character does not hide the lines before it")
    void aCutManifestLineDoesNotHideTheOthers(@TempDir Path dir) throws Exception {
        Path manifest = dir.resolve("manifest.txt");
        cutManifest(manifest);

        assertThat(GeneratedOutputManifest.read(manifest))
                .containsExactly(java.util.Map.entry("a/A.class", "1".repeat(64)));
    }

    // Pins ENGINE-MANIFEST-10.
    @Test
    @DisplayName("a line appended after a broken one starts on a new line")
    void anAppendAfterABrokenLineStartsOnANewLine(@TempDir Path dir) throws Exception {
        Path manifest = dir.resolve("manifest.txt");
        cutManifest(manifest);

        GeneratedOutputManifest.append(manifest, "a/C.class", "3".repeat(64));

        assertThat(GeneratedOutputManifest.read(manifest))
                .containsEntry("a/A.class", "1".repeat(64))
                .containsEntry("a/C.class", "3".repeat(64));
    }

    @Test
    @DisplayName("a run removes what a killed run left of a staged file")
    void aRunRemovesLeftoverStagedFiles(@TempDir Path dir) throws Exception {
        Path classes = prepare(dir, "1");
        Path left = Files.createFile(classes.resolve(".kekrop-staged-0123456789abcdef.tmp"));

        run(classes, dir, (file, content) -> assertThat(left).doesNotExist());

        assertThat(left).doesNotExist();
    }

    /** One whole line, then one that breaks off inside a two-byte character. */
    private static void cutManifest(@NotNull Path manifest) throws IOException {
        byte[] whole = ("a/A.class " + "1".repeat(64) + "\na/é").getBytes(StandardCharsets.UTF_8);
        Files.write(manifest, java.util.Arrays.copyOf(whole, whole.length - 1));
    }

    @NotNull
    private static String companionPath() {
        return OutputsTarget.class.getName().replace('.', '/')
                + OutputsHandler.COMPANION_SUFFIX
                + ".class";
    }

    @NotNull
    private static Path prepare(@NotNull Path dir, @NotNull String value) throws IOException {
        Path classes = dir.resolve("target/classes");
        String resource = OutputsTarget.class.getName().replace('.', '/') + ".class";
        Path target = classes.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = OutputsTarget.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).isNotNull();
            Files.copy(in, target);
        }
        input(classes, value);
        return classes;
    }

    private static void input(@NotNull Path classes, @NotNull String value) throws IOException {
        Path input = classes.resolve(OutputsHandler.INPUT);
        Files.createDirectories(input.getParent());
        Files.writeString(input, value, StandardCharsets.UTF_8);
    }

    private static void stopBefore(
            @NotNull Path classes, @NotNull Path dir, @NotNull String relativePath) {
        Path stopAt = classes.resolve(relativePath);
        assertThatThrownBy(() ->
                        run(
                                classes,
                                dir,
                                (file, content) -> {
                                    if (file.equals(stopAt)) {
                                        throw new IOException("stopped");
                                    }
                                }))
                .isInstanceOf(EngineException.class)
                .hasRootCauseMessage("stopped");
    }

    private static void run(
            @NotNull Path classes, @NotNull Path dir, @NotNull WriteListener listener) {
        try {
            Path service = dir.resolve("handler-registration");
            Files.write(service, List.of(OutputsHandler.class.getName()));
            URL url = service.toUri().toURL();
            ClassLoader loader =
                    new ClassLoader(KekropEngineWriteAheadTest.class.getClassLoader()) {
                        @Override
                        public Enumeration<URL> getResources(String name) throws IOException {
                            if (("META-INF/services/" + Handler.class.getName()).equals(name)) {
                                return Collections.enumeration(Collections.singletonList(url));
                            }
                            return super.getResources(name);
                        }
                    };
            new KekropEngine().run(new EngineInput(classes, loader, listener));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
