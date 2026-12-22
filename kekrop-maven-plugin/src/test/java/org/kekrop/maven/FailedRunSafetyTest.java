package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.kekrop.maven.FailedRunRebuildTest.assertSameClassesAsCleanBuild;
import static org.kekrop.maven.FailedRunRebuildTest.blockBuildArtifact;
import static org.kekrop.maven.FailedRunRebuildTest.blockCompanionPackage;
import static org.kekrop.maven.FailedRunRebuildTest.classFileOf;
import static org.kekrop.maven.FailedRunRebuildTest.compile;
import static org.kekrop.maven.FailedRunRebuildTest.compileOne;
import static org.kekrop.maven.FailedRunRebuildTest.compiledBytes;
import static org.kekrop.maven.FailedRunRebuildTest.run;
import static org.kekrop.maven.FailedRunRebuildTest.runKilledBetweenWrites;
import static org.kekrop.maven.FailedRunRebuildTest.unblock;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.EngineException;
import org.kekrop.maven.FailedRunRebuildTest.Goal;
import org.kekrop.maven.FailedRunRebuildTest.Workspace;
import org.kekrop.maven.fixture.failedrun.FailedRunFirst;
import org.kekrop.maven.fixture.failedrun.FailedRunSecond;
import org.kekrop.maven.fixture.failedrun.OutputsHandler;
import org.kekrop.maven.fixture.failedrun.OutputsTarget;

/**
 * What a failed or killed run must leave safe, beyond the equality with a clean build that {@link
 * FailedRunRebuildTest} checks. The goals share this code, so each scenario runs with the wiring of
 * {@code generate} only.
 * <p>
 * "Replaced in one step" is observed through a hard link taken to a file before a run: it still holds
 * the former bytes afterwards only if the run did not write into that file.
 */
@DisplayName("what a failed or killed run leaves behind")
class FailedRunSafetyTest {

    // Pins MAVEN-PLUGIN-PRISTINE-5.
    @Test
    @DisplayName("classes compiled after a run that failed after all writes are not overwritten")
    void classesCompiledAfterAFailureFollowingAllWritesAreNotOverwritten(@TempDir Path dir)
            throws Exception {
        Workspace clean = cleanBuild(dir, true);
        Workspace failed = workspace(dir, "failed");
        compile(failed, false);
        failRun(failed, blockBuildArtifact(failed));
        compile(failed, true);

        run(failed);

        assertSameClassesAsCleanBuild(failed, clean);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-5.
    @Test
    @DisplayName("classes compiled after a write failure between two classes are not overwritten")
    void classesCompiledAfterAWriteFailureBetweenClassesAreNotOverwritten(@TempDir Path dir)
            throws Exception {
        Workspace clean = cleanBuild(dir, true);
        Workspace failed = workspace(dir, "failed");
        compile(failed, false);
        failRun(failed, blockCompanionPackage(failed));
        compile(failed, true);

        run(failed);

        assertSameClassesAsCleanBuild(failed, clean);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-5.
    @Test
    @DisplayName("classes compiled after a killed run are not overwritten")
    void classesCompiledAfterAKilledRunAreNotOverwritten(@TempDir Path dir) throws Exception {
        Workspace clean = cleanBuild(dir, true);
        Workspace killed = workspace(dir, "killed");
        compile(killed, false);
        runKilledBetweenWrites(killed, dir.resolve("disk-at-kill"));
        compile(killed, true);

        run(killed);

        assertSameClassesAsCleanBuild(killed, clean);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-7.
    @Test
    @DisplayName("the pristine copy of a read-only class file is writable")
    void pristineCopyOfAReadOnlyClassFileIsWritable(@TempDir Path dir) throws Exception {
        Workspace workspace = workspace(dir, "readonly");
        compile(workspace, false);
        Path classFile = classFileOf(workspace, FailedRunFirst.class);
        assertThat(classFile.toFile().setWritable(false)).isTrue();

        try {
            PristineStore.beforeGenerate(
                    workspace.classesDir(), workspace.pristineDir(), workspace.indexFile());

            Path copy =
                    workspace
                            .pristineDir()
                            .resolve(workspace.classesDir().relativize(classFile).toString());
            assertThat(isOwnerWritable(copy)).as("the pristine copy is writable").isTrue();
        } finally {
            makeWritable(workspace.target());
        }
    }

    // Pins MAVEN-PLUGIN-PRISTINE-7.
    @Test
    @DisplayName("a run over a read-only class file does not block the next build")
    void aRunOverAReadOnlyClassFileDoesNotBlockTheNextBuild(@TempDir Path dir) throws Exception {
        Workspace clean = cleanBuild(dir, false);
        Workspace workspace = workspace(dir, "readonly");
        compile(workspace, false);
        Path classFile = classFileOf(workspace, FailedRunSecond.class);
        assertThat(classFile.toFile().setWritable(false)).isTrue();

        try {
            // Whether this run can write the class depends on the platform; either way the user
            // then clears the flag on the class file, and only there.
            @SuppressWarnings("ThrowableNotThrown") // either outcome is accepted here
            Throwable _ = catchThrowable(() -> run(workspace));
            assertThat(classFile.toFile().setWritable(true)).isTrue();

            run(workspace);

            assertSameClassesAsCleanBuild(workspace, clean);
        } finally {
            makeWritable(workspace.target());
        }
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName("the engine replaces a class it rewrites in one step")
    void theEngineReplacesARewrittenClassInOneStep(@TempDir Path dir) throws Exception {
        Workspace workspace = workspace(dir, "rewrite");
        compile(workspace, false);
        Path former = dir.resolve("former-bytes");
        Files.createLink(former, classFileOf(workspace, FailedRunFirst.class));

        run(workspace);

        assertThat(Files.readAllBytes(former))
                .as("the file that was there before the write")
                .isEqualTo(compiledBytes(FailedRunFirst.class));
    }

    // Pins ENGINE-RUN-15.
    @Test
    @DisplayName("the engine replaces a class it created in one step")
    void theEngineReplacesACreatedClassInOneStep(@TempDir Path dir) throws Exception {
        Workspace workspace = outputsWorkspace(dir, "created");
        input(workspace, OutputsHandler.CLASS_INPUT, "1");
        run(workspace);
        Path created = createdClass(workspace);
        byte[] formerBytes = Files.readAllBytes(created);
        Path former = dir.resolve("former-bytes");
        Files.createLink(former, created);
        input(workspace, OutputsHandler.CLASS_INPUT, "2");

        run(workspace);

        assertThat(Files.readAllBytes(created)).isNotEqualTo(formerBytes);
        assertThat(Files.readAllBytes(former))
                .as("the file that was there before the write")
                .isEqualTo(formerBytes);
    }

    // Pins ENGINE-RUN-15.
    @Test
    @DisplayName("the engine replaces a registered resource in one step")
    void theEngineReplacesAResourceInOneStep(@TempDir Path dir) throws Exception {
        Workspace workspace = outputsWorkspace(dir, "resource");
        input(workspace, OutputsHandler.RESOURCE_INPUT, "one");
        run(workspace);
        Path former = dir.resolve("former-bytes");
        Files.createLink(former, workspace.classesDir().resolve(OutputsHandler.OUTPUT_RESOURCE));
        input(workspace, OutputsHandler.RESOURCE_INPUT, "two");

        run(workspace);

        assertThat(former).as("the file that was there before the write").hasContent("one");
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName("the restore replaces a class file in one step, without writing into it")
    void theRestoreReplacesAClassFileInOneStep(@TempDir Path dir) throws Exception {
        Path classesDir = dir.resolve("target/classes");
        Path pristineDir = dir.resolve("target/kekrop/pristine");
        Path indexFile = dir.resolve("target/kekrop/pristine-index.properties");
        Path classFile = classesDir.resolve("A.class");
        byte[] original = {1, 2, 3};
        byte[] rewritten = {4, 5, 6, 7};
        Files.createDirectories(classesDir);
        Files.createDirectories(pristineDir);
        Files.write(classFile, rewritten);
        Files.write(pristineDir.resolve("A.class"), original);
        writeVersionOneIndex(indexFile, Map.of("A.class", PristineStore.sha256(classFile)));
        Path former = dir.resolve("former-bytes");
        Files.createLink(former, classFile);

        PristineStore.beforeGenerate(classesDir, pristineDir, indexFile);

        assertThat(classFile).hasBinaryContent(original);
        assertThat(Files.readAllBytes(former))
                .as("the file that was there before the restore")
                .isEqualTo(rewritten);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-2.
    @Test
    @DisplayName("a run killed during the restore, some classes restored, is repaired by the next")
    void aRunKilledDuringTheRestoreIsRepairedByTheNext(@TempDir Path dir) throws Exception {
        Workspace clean = cleanBuild(dir, false);
        Workspace killed = workspace(dir, "killed");
        compile(killed, false);
        run(killed);
        // The restore got as far as the first class.
        compileOne(killed, FailedRunFirst.class, false);

        run(killed);

        assertSameClassesAsCleanBuild(killed, clean);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-4.
    @Test
    @DisplayName("the next successful run after a failed one leaves no extra file in the output")
    void noStagingFileStaysAfterAFailedRun(@TempDir Path dir) throws Exception {
        Workspace clean = cleanBuild(dir, false);
        Workspace failed = workspace(dir, "failed");
        compile(failed, false);
        failRun(failed, blockCompanionPackage(failed));

        run(failed);

        assertThat(outputFiles(failed)).containsExactlyInAnyOrderElementsOf(outputFiles(clean));
    }

    // Pins MAVEN-PLUGIN-PRISTINE-4.
    @Test
    @DisplayName("the next successful run after a killed one leaves no extra file in the output")
    void noStagingFileStaysAfterAKilledRun(@TempDir Path dir) throws Exception {
        Workspace clean = cleanBuild(dir, false);
        Workspace killed = workspace(dir, "killed");
        compile(killed, false);
        runKilledBetweenWrites(killed, dir.resolve("disk-at-kill"));

        run(killed);

        assertThat(outputFiles(killed)).containsExactlyInAnyOrderElementsOf(outputFiles(clean));
    }

    // Pins MAVEN-PLUGIN-PRISTINE-13.
    @Test
    @DisplayName("an index of format version 1 is restored from")
    void anIndexOfFormatVersionOneIsRestoredFrom(@TempDir Path dir) throws Exception {
        Workspace clean = cleanBuild(dir, false);
        Workspace old = workspace(dir, "old");
        Map<String, String> index = new java.util.LinkedHashMap<>();
        for (Class<?> type : List.of(FailedRunFirst.class, FailedRunSecond.class)) {
            Path woven = classFileOf(old, type);
            Files.createDirectories(woven.getParent());
            Files.copy(classFileOf(clean, type), woven);
            String relative = old.classesDir().relativize(woven).toString().replace('\\', '/');
            Path pristine = old.pristineDir().resolve(relative);
            Files.createDirectories(pristine.getParent());
            Files.write(pristine, compiledBytes(type));
            index.put(relative, PristineStore.sha256(woven));
        }
        writeVersionOneIndex(old.indexFile(), index);

        run(old);

        for (Class<?> type : List.of(FailedRunFirst.class, FailedRunSecond.class)) {
            assertThat(classFileOf(old, type)).hasSameBinaryContentAs(classFileOf(clean, type));
        }
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName("a resource written by a failed run does not stand in the next run's way")
    void aResourceWrittenByAFailedRunDoesNotBlockTheNextRun(@TempDir Path dir) throws Exception {
        Workspace workspace = outputsWorkspace(dir, "resource");
        input(workspace, OutputsHandler.RESOURCE_INPUT, "one");
        failRun(workspace, blockBuildArtifact(workspace));

        run(workspace);

        assertThat(workspace.classesDir().resolve(OutputsHandler.OUTPUT_RESOURCE))
                .hasContent("one");
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName("a class created by a failed run does not stand in the next run's way")
    void aClassCreatedByAFailedRunDoesNotBlockTheNextRun(@TempDir Path dir) throws Exception {
        Workspace workspace = outputsWorkspace(dir, "created");
        input(workspace, OutputsHandler.CLASS_INPUT, "1");
        failRun(workspace, blockBuildArtifact(workspace));
        byte[] written = Files.readAllBytes(createdClass(workspace));

        run(workspace);

        assertThat(createdClass(workspace)).hasBinaryContent(written);
    }

    // Pins ENGINE-MANIFEST-3.
    @Test
    @DisplayName("content a failed run wrote over an earlier output is recognized and replaced")
    void contentAFailedRunWroteOverAnEarlierOutputIsRecognized(@TempDir Path dir) throws Exception {
        Workspace workspace = outputsWorkspace(dir, "changed");
        input(workspace, OutputsHandler.RESOURCE_INPUT, "one");
        run(workspace);
        input(workspace, OutputsHandler.RESOURCE_INPUT, "two");
        failRun(workspace, blockBuildArtifact(workspace));
        input(workspace, OutputsHandler.RESOURCE_INPUT, "three");

        run(workspace);

        assertThat(workspace.classesDir().resolve(OutputsHandler.OUTPUT_RESOURCE))
                .hasContent("three");
    }

    @NotNull
    private static Workspace workspace(@NotNull Path dir, @NotNull String name) throws IOException {
        return Workspace.of(Goal.GENERATE, dir.resolve(name));
    }

    @NotNull
    private static Workspace cleanBuild(@NotNull Path dir, boolean changedSource) throws Exception {
        Workspace clean = workspace(dir, "clean");
        compile(clean, changedSource);
        run(clean);
        return clean;
    }

    /** A workspace whose only handler is {@link OutputsHandler}, its handled class compiled. */
    @NotNull
    private static Workspace outputsWorkspace(@NotNull Path dir, @NotNull String name)
            throws IOException {
        Workspace workspace = workspace(dir, name);
        Files.write(workspace.handlerService(), List.of(OutputsHandler.class.getName()));
        compileOne(workspace, OutputsTarget.class, false);
        return workspace;
    }

    private static void input(
            @NotNull Workspace workspace, @NotNull String path, @NotNull String text)
            throws IOException {
        Path file = workspace.classesDir().resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    @NotNull
    private static Path createdClass(@NotNull Workspace workspace) {
        return workspace
                .classesDir()
                .resolve(
                        OutputsTarget.class.getName().replace('.', '/')
                                + OutputsHandler.COMPANION_SUFFIX
                                + ".class");
    }

    /** A run that fails on {@code blocker}, which is removed afterwards. */
    private static void failRun(@NotNull Workspace workspace, @NotNull Path blocker)
            throws IOException {
        assertThatThrownBy(() -> run(workspace)).isInstanceOf(EngineException.class);
        unblock(blocker);
    }

    @NotNull
    private static List<String> outputFiles(@NotNull Workspace workspace) throws IOException {
        try (Stream<Path> walk = Files.walk(workspace.classesDir())) {
            return walk.filter(Files::isRegularFile)
                    .map(file -> workspace.classesDir().relativize(file).toString())
                    .toList();
        }
    }

    private static void writeVersionOneIndex(
            @NotNull Path indexFile, @NotNull Map<String, String> entries) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("format.version", "1");
        entries.forEach(properties::setProperty);
        Files.createDirectories(indexFile.getParent());
        try (OutputStream out = Files.newOutputStream(indexFile)) {
            properties.store(out, "version 1 index");
        }
    }

    private static boolean isOwnerWritable(@NotNull Path file) throws IOException {
        PosixFileAttributeView posix =
                Files.getFileAttributeView(file, PosixFileAttributeView.class);
        if (posix != null) {
            return posix.readAttributes().permissions().contains(PosixFilePermission.OWNER_WRITE);
        }
        return !Files.readAttributes(file, DosFileAttributes.class).isReadOnly();
    }

    /** Lets the temporary directory be deleted on a platform that refuses read-only files. */
    private static void makeWritable(@NotNull Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile)
                    .forEach(file -> assertThat(file.toFile().setWritable(true)).isTrue());
        }
    }
}
