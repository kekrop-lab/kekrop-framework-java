package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What {@link PristineStore} puts on disk ahead of a write, and reads back after a stopped run. */
@DisplayName("the rows recorded ahead of a write")
class PristineStoreWriteAheadTest {

    // Pins MAVEN-PLUGIN-PRISTINE-5.
    @Test
    @DisplayName("every hash recorded for a class is restored from, also for an unusual path")
    void everyRecordedHashIsRestoredFrom(@TempDir Path dir) throws IOException {
        Workspace workspace = new Workspace(dir);
        String name = " lead/Ünicode name=a#b.class";
        Path classFile = workspace.compile(name, "original");
        Map<String, String> snapshot = workspace.beforeGenerate();
        workspace.beforeWrite(snapshot, classFile, "woven");
        workspace.beforeWrite(snapshot, classFile, "nest-patched");

        for (String written : new String[] {"woven", "nest-patched"}) {
            Files.writeString(classFile, written);
            byte[] index = Files.readAllBytes(workspace.index);
            workspace.beforeGenerate();
            assertThat(classFile).hasContent("original");
            Files.write(workspace.index, index);
        }
    }

    // Pins MAVEN-PLUGIN-PRISTINE-5.
    @Test
    @DisplayName("a row a killed run did not finish is not read, and the rows before it are")
    void anUnfinishedRowIsNotRead(@TempDir Path dir) throws IOException {
        Workspace workspace = new Workspace(dir);
        Path classFile = workspace.compile("A.class", "original");
        Map<String, String> snapshot = workspace.beforeGenerate();
        workspace.beforeWrite(snapshot, classFile, "woven");
        Files.writeString(
                workspace.index,
                "written.0123=B.cla\\u00",
                StandardCharsets.US_ASCII,
                StandardOpenOption.APPEND);
        Files.writeString(classFile, "woven");

        workspace.beforeGenerate();

        assertThat(classFile).hasContent("original");
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName(
            "nothing is recorded for an unchanged class, a new file or a file outside the output")
    void onlyAChangingSnapshotClassIsRecorded(@TempDir Path dir) throws IOException {
        Workspace workspace = new Workspace(dir);
        Path classFile = workspace.compile("A.class", "original");
        Map<String, String> snapshot = workspace.beforeGenerate();

        workspace.beforeWrite(snapshot, classFile, "original");
        workspace.beforeWrite(snapshot, workspace.output.resolve("New.class"), "woven");
        workspace.beforeWrite(snapshot, dir.resolve("kekrop/artifact"), "woven");

        assertThat(workspace.index).doesNotExist();
    }

    // Pins MAVEN-PLUGIN-PRISTINE-7.
    @Test
    @DisplayName("a read-only pristine copy left behind does not block the run")
    void aReadOnlyCopyLeftBehindDoesNotBlock(@TempDir Path dir) throws IOException {
        Workspace workspace = new Workspace(dir);
        workspace.compile("A.class", "original");
        Path copy = workspace.pristine.resolve("A.class");
        Files.createDirectories(copy.getParent());
        Files.writeString(copy, "older");
        assertThat(copy.toFile().setWritable(false)).isTrue();

        workspace.beforeGenerate();

        assertThat(copy).hasContent("original");
        assertThat(Files.isWritable(copy)).isTrue();
    }

    // Pins ENGINE-MANIFEST-10.
    @Test
    @DisplayName("an engine manifest line cut inside a character does not hide the lines before it")
    void aCutEngineManifestLineDoesNotHideTheOthers(@TempDir Path dir) throws IOException {
        Workspace workspace = new Workspace(dir);
        Path created = workspace.compile("Created.class", "the engine's");
        String tag =
                HexFormat.of()
                        .formatHex(sha256(workspace.output.toAbsolutePath().normalize().toString()))
                        .substring(0, 16);
        Path manifest = dir.resolve("kekrop/generated-outputs-" + tag + ".txt");
        Files.createDirectories(manifest.getParent());
        byte[] whole =
                ("Created.class " + PristineStore.sha256(created) + "\na/é")
                        .getBytes(StandardCharsets.UTF_8);
        Files.write(manifest, Arrays.copyOf(whole, whole.length - 1));

        assertThat(workspace.beforeGenerate()).doesNotContainKey("Created.class");
    }

    // Pins MAVEN-PLUGIN-PRISTINE-4.
    @Test
    @DisplayName("what a killed run left of a staged file is removed before the classes are read")
    void leftoverStagedFilesAreRemoved(@TempDir Path dir) throws IOException {
        Workspace workspace = new Workspace(dir);
        workspace.compile("a/A.class", "original");
        Path left = workspace.compile("a/.kekrop-staged-0123456789abcdef.tmp", "half");

        workspace.beforeGenerate();

        assertThat(left).doesNotExist();
    }

    private static byte[] sha256(@NotNull String text) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class Workspace {

        private final Path output;
        private final Path pristine;
        private final Path index;

        Workspace(@NotNull Path dir) {
            this.output = dir.resolve("classes");
            this.pristine = dir.resolve("kekrop/pristine");
            this.index = dir.resolve("kekrop/pristine-index.properties");
        }

        @NotNull
        Path compile(@NotNull String name, @NotNull String content) throws IOException {
            Path file = output.resolve(name);
            Files.createDirectories(file.getParent());
            return Files.writeString(file, content);
        }

        @NotNull
        Map<String, String> beforeGenerate() throws IOException {
            return PristineStore.beforeGenerate(output, pristine, index);
        }

        void beforeWrite(
                @NotNull Map<String, String> snapshot, @NotNull Path file, @NotNull String content)
                throws IOException {
            PristineStore.beforeWrite(
                    output, index, snapshot, file, content.getBytes(StandardCharsets.UTF_8));
        }
    }
}
