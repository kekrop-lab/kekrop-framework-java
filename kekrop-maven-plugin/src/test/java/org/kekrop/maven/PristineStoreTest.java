package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit oracle for {@link PristineStore}, the Maven-agnostic seam behind the idempotent-re-run
 * mechanism.
 * <p>
 * Every scenario works directly with fabricated class-file bytes under a {@code @TempDir} — no real
 * bytecode, no {@code MavenProject}, mirroring {@code HandlerDescriptorScannerTest}'s "test the
 * Maven-agnostic core with real files" style. {@code outputDirectory}, {@code pristineDirectory} and
 * {@code indexFile} are always three DISTINCT trees, exactly like the real {@code KekropMojo} wiring
 * ({@code target/classes} vs. {@code target/kekrop/pristine} vs. {@code target/kekrop/pristine-index.properties}).
 */
class PristineStoreTest {

    private static final String TARGET_CLASS = "org/kekrop/it/Target.class";

    // Pins MAVEN-PLUGIN-PRISTINE-7
    @Test
    void firstRunHasNothingToRestoreAndSnapshotsEveryClassFile(@TempDir Path dir)
            throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");
        writeFile(outputDirectory.resolve(TARGET_CLASS), "compiler-original");

        Map<String, String> preHashes =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);

        assertThat(preHashes).containsOnlyKeys(TARGET_CLASS);
        assertThat(preHashes.get(TARGET_CLASS))
                .isEqualTo(PristineStore.sha256(outputDirectory.resolve(TARGET_CLASS)));
        assertThat(readFile(outputDirectory.resolve(TARGET_CLASS))).isEqualTo("compiler-original");
        assertThat(readFile(pristineDirectory.resolve(TARGET_CLASS)))
                .isEqualTo("compiler-original");
    }

    // Pins MAVEN-PLUGIN-PRISTINE-7
    @Test
    void snapshotIgnoresNonClassFilesKeysNestedClassesBySlashPathAndReturnsAnImmutableMap(
            @TempDir Path dir) throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");
        writeFile(outputDirectory.resolve(TARGET_CLASS), "compiler-original");
        writeFile(outputDirectory.resolve("META-INF/some.properties"), "not-a-class");

        Map<String, String> preHashes =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);

        assertThat(preHashes).containsOnlyKeys(TARGET_CLASS);
        assertThat(pristineDirectory.resolve("META-INF/some.properties")).doesNotExist();
        assertThat(preHashes).isUnmodifiable();
    }

    // Pins MAVEN-PLUGIN-PRISTINE-8
    @Test
    void aClassCreatedDuringGenerationIsNeitherIndexedNorKeptAsAPristineCopy(@TempDir Path dir)
            throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");
        String createdRelPath = "org/kekrop/it/TargetCompanion.class";
        writeFile(outputDirectory.resolve(TARGET_CLASS), "compiler-original");

        Map<String, String> preHashes =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
        writeFile(outputDirectory.resolve(TARGET_CLASS), "rewritten-by-plugin");
        // A handler creates a brand-new class from scratch: it has no pre-generation hash.
        writeFile(outputDirectory.resolve(createdRelPath), "created-by-handler");
        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, preHashes);

        assertThat(readIndex(indexFile)).containsOnlyKeys(TARGET_CLASS);
        assertThat(pristineDirectory.resolve(createdRelPath)).doesNotExist();
    }

    // Pins MAVEN-PLUGIN-PRISTINE-5
    @Test
    void restoresOwnUntouchedOutputFromAPreviousRun(@TempDir Path dir) throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");

        // Simulate a previous run's end state: target/classes holds the REWRITTEN bytes, the
        // pristine copy
        // holds the pre-generation (compiler-original) bytes, and the index records the rewritten
        // bytes'
        // hash as the "our own untouched output" fingerprint.
        writeFile(outputDirectory.resolve(TARGET_CLASS), "rewritten-by-plugin");
        writeFile(pristineDirectory.resolve(TARGET_CLASS), "compiler-original");
        writeIndex(indexFile, Map.of(TARGET_CLASS, sha256Of("rewritten-by-plugin")));

        Map<String, String> preHashes =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);

        assertThat(readFile(outputDirectory.resolve(TARGET_CLASS))).isEqualTo("compiler-original");
        assertThat(preHashes.get(TARGET_CLASS)).isEqualTo(sha256Of("compiler-original"));
    }

    // Pins MAVEN-PLUGIN-PRISTINE-5
    @Test
    void treatsARecompiledClassAsFreshInsteadOfRestoringIt(@TempDir Path dir) throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");

        // The index still names a PREVIOUS rewritten hash, but the compiler has since replaced the
        // class
        // file with genuinely new bytes (a real recompilation) - the recorded hash no longer
        // matches.
        writeFile(outputDirectory.resolve(TARGET_CLASS), "freshly-recompiled");
        writeFile(pristineDirectory.resolve(TARGET_CLASS), "stale-pristine-copy");
        writeIndex(
                indexFile,
                Map.of(TARGET_CLASS, sha256Of("stale-rewritten-hash-that-no-longer-matches")));

        Map<String, String> preHashes =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);

        // Not restored: the freshly-compiled bytes stand.
        assertThat(readFile(outputDirectory.resolve(TARGET_CLASS))).isEqualTo("freshly-recompiled");
        assertThat(preHashes.get(TARGET_CLASS)).isEqualTo(sha256Of("freshly-recompiled"));
        // The stale pristine copy was dropped, then the (unconditional) snapshot step re-copied the
        // now-current, freshly-recompiled bytes over it.
        assertThat(readFile(pristineDirectory.resolve(TARGET_CLASS)))
                .isEqualTo("freshly-recompiled");
    }

    // Pins MAVEN-PLUGIN-PRISTINE-5
    @Test
    void dropsAnIndexEntryWhoseClassFileNoLongerExists(@TempDir Path dir) throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");
        String removedRelPath = "org/kekrop/it/Removed.class";

        // The index still names a class that no longer exists in target/classes (removed source,
        // renamed
        // class, ...); its orphaned pristine copy is on disk.
        writeFile(pristineDirectory.resolve(removedRelPath), "orphaned-pristine-copy");
        writeIndex(indexFile, Map.of(removedRelPath, sha256Of("whatever")));
        Files.createDirectories(outputDirectory);

        Map<String, String> preHashes =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);

        assertThat(preHashes).doesNotContainKey(removedRelPath);
        assertThat(pristineDirectory.resolve(removedRelPath)).doesNotExist();
    }

    // Pins MAVEN-PLUGIN-PRISTINE-6
    @Test
    void failsFastWhenAnIndexEntrysPristineCopyIsMissing(@TempDir Path dir) throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");

        // The class file matches the recorded post-generation hash (our own untouched output), but
        // the
        // pristine copy that should back it up is missing - a corrupted target/kekrop state.
        writeFile(outputDirectory.resolve(TARGET_CLASS), "our-own-output");
        writeIndex(indexFile, Map.of(TARGET_CLASS, sha256Of("our-own-output")));
        // Deliberately no pristine copy written.

        assertThatThrownBy(() ->
                        PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile))
                .isInstanceOf(PristineStoreException.class)
                .hasMessageContaining(TARGET_CLASS)
                .hasMessageContaining("mvn clean");
    }

    // Pins MAVEN-PLUGIN-PRISTINE-8
    @Test
    void afterGeneratePrunesThePristineCopyOfAClassUnchangedByThisRun(@TempDir Path dir)
            throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");
        writeFile(outputDirectory.resolve(TARGET_CLASS), "same-before-and-after");

        Map<String, String> preHashes =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
        // The engine left this class untouched.
        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, preHashes);

        assertThat(pristineDirectory.resolve(TARGET_CLASS)).doesNotExist();
        assertThat(readIndex(indexFile)).doesNotContainKey(TARGET_CLASS);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-8
    @Test
    void afterGenerateKeepsThePristineCopyAndRecordsTheNewHashOfAClassChangedByThisRun(
            @TempDir Path dir) throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");
        writeFile(outputDirectory.resolve(TARGET_CLASS), "compiler-original");

        Map<String, String> preHashes =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
        // The engine rewrote this class.
        writeFile(outputDirectory.resolve(TARGET_CLASS), "rewritten-by-plugin");
        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, preHashes);

        assertThat(readFile(pristineDirectory.resolve(TARGET_CLASS)))
                .isEqualTo("compiler-original");
        assertThat(readIndex(indexFile).get(TARGET_CLASS))
                .isEqualTo(sha256Of("rewritten-by-plugin"));
    }

    // Pins MAVEN-PLUGIN-PRISTINE-9
    @Test
    void aSecondRunWithNoInterveningCleanRestoresTheCompilerBytesBeforeGeneratingAgain(
            @TempDir Path dir) throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");
        writeFile(outputDirectory.resolve(TARGET_CLASS), "compiler-original");

        // --- Run 1 ---
        Map<String, String> pre1 =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
        writeFile(
                outputDirectory.resolve(TARGET_CLASS),
                "rewritten-by-plugin"); // simulated handler rewrite
        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, pre1);
        assertThat(readFile(outputDirectory.resolve(TARGET_CLASS)))
                .isEqualTo("rewritten-by-plugin");

        // --- Run 2, no intervening clean ---
        Map<String, String> pre2 =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
        // Restored to the compiler-original bytes BEFORE the (simulated) engine call below runs.
        assertThat(readFile(outputDirectory.resolve(TARGET_CLASS))).isEqualTo("compiler-original");
        writeFile(
                outputDirectory.resolve(TARGET_CLASS),
                "rewritten-by-plugin"); // same rewrite, applied once
        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, pre2);

        assertThat(readFile(outputDirectory.resolve(TARGET_CLASS)))
                .isEqualTo("rewritten-by-plugin");
    }

    // Pins MAVEN-PLUGIN-PRISTINE-4
    @Test
    void writesNothingUnderTargetKekropIntoTheOutputDirectory(@TempDir Path dir)
            throws IOException {
        Path outputDirectory = dir.resolve("classes");
        // Mirrors the real KekropMojo wiring: target/kekrop is a SIBLING of target/classes, never
        // nested
        // under it (the "nothing under target/kekrop/ may reach target/classes" requirement).
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");
        writeFile(outputDirectory.resolve(TARGET_CLASS), "compiler-original");

        Map<String, String> preHashes =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
        writeFile(outputDirectory.resolve(TARGET_CLASS), "rewritten-by-plugin");
        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, preHashes);

        try (Stream<Path> walk = Files.walk(outputDirectory)) {
            assertThat(
                            walk.filter(Files::isRegularFile)
                                    .map(outputDirectory::relativize)
                                    .map(Path::toString))
                    .containsExactly(TARGET_CLASS.replace('/', java.io.File.separatorChar));
        }
        assertThat(outputDirectory.resolve("kekrop")).doesNotExist();
    }

    // Pins MAVEN-PLUGIN-PRISTINE-9
    @Test
    void aThirdConsecutiveRunWithNoInterveningCleanStillRestoresCorrectly(@TempDir Path dir)
            throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");
        writeFile(outputDirectory.resolve(TARGET_CLASS), "compiler-original");

        // --- Run 1, 2, 3, no intervening clean: the same rewrite is applied every time, and every
        // run must
        //     see the SAME compiler-original bytes before generating - "it worked twice" is not
        // enough
        //     evidence the mechanism is actually idempotent rather than merely tolerating exactly
        // one re-run. ---
        for (int run = 1; run <= 3; run++) {
            Map<String, String> pre =
                    PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
            assertThat(readFile(outputDirectory.resolve(TARGET_CLASS)))
                    .as("bytes seen by run %d before generation", run)
                    .isEqualTo("compiler-original");
            writeFile(outputDirectory.resolve(TARGET_CLASS), "rewritten-by-plugin");
            PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, pre);
        }

        assertThat(readFile(outputDirectory.resolve(TARGET_CLASS)))
                .isEqualTo("rewritten-by-plugin");
        assertThat(readFile(pristineDirectory.resolve(TARGET_CLASS)))
                .isEqualTo("compiler-original");
        assertThat(readIndex(indexFile)).containsOnlyKeys(TARGET_CLASS);
    }

    // Pins MAVEN-PLUGIN-PRISTINE-10
    @Test
    void partialRecompilationTreatsTheRecompiledClassAsFreshWhileStillRestoringTheUntouchedClass(
            @TempDir Path dir) throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");
        String classA = "org/kekrop/it/A.class";
        String classB = "org/kekrop/it/B.class";
        writeFile(outputDirectory.resolve(classA), "compiler-original-A");
        writeFile(outputDirectory.resolve(classB), "compiler-original-B");

        // --- Run 1: both classes get rewritten. ---
        Map<String, String> pre1 =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
        writeFile(outputDirectory.resolve(classA), "rewritten-A");
        writeFile(outputDirectory.resolve(classB), "rewritten-B");
        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, pre1);

        // --- Between runs: a REAL partial recompilation. The developer edits A.java only; javac
        // replaces
        //     A's class file with genuinely new bytes and leaves B's class file untouched on disk -
        // it still
        //     carries this plugin's own rewritten-run-1 output, exactly as an incremental compiler
        // run that
        //     skips an unchanged source leaves it (empirically confirmed: a real
        // maven-compiler-plugin run
        //     recompiles only the changed source and does not touch the sibling class file). ---
        writeFile(outputDirectory.resolve(classA), "recompiled-A-v2");

        // --- Run 2, no intervening clean. ---
        Map<String, String> pre2 =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);

        // A: the recompiled bytes do not match the recorded post-generation hash - treated as
        // fresh, left
        // exactly as the compiler just produced it, NOT restored to the (now stale) run-1 pristine
        // copy.
        assertThat(readFile(outputDirectory.resolve(classA))).isEqualTo("recompiled-A-v2");
        assertThat(pre2.get(classA)).isEqualTo(sha256Of("recompiled-A-v2"));

        // B: untouched by the compiler - its hash still matches the recorded post-generation hash,
        // so it is
        // restored to the compiler-original bytes before the engine runs again, exactly like a run
        // right
        // after 'clean' would see it.
        assertThat(readFile(outputDirectory.resolve(classB))).isEqualTo("compiler-original-B");
        assertThat(pre2.get(classB)).isEqualTo(sha256Of("compiler-original-B"));

        // --- The engine runs again over both classes. ---
        writeFile(outputDirectory.resolve(classA), "rewritten-A-v2");
        writeFile(outputDirectory.resolve(classB), "rewritten-B");
        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, pre2);

        assertThat(readFile(outputDirectory.resolve(classA))).isEqualTo("rewritten-A-v2");
        assertThat(readFile(outputDirectory.resolve(classB))).isEqualTo("rewritten-B");
        // A's pristine copy must now protect the NEW compiler-original bytes (recompiled-A-v2), not
        // the
        // stale run-1 ones - otherwise a THIRD run would wrongly restore A to bytes the compiler
        // never
        // actually produced this time around.
        assertThat(readFile(pristineDirectory.resolve(classA))).isEqualTo("recompiled-A-v2");
        assertThat(readFile(pristineDirectory.resolve(classB))).isEqualTo("compiler-original-B");
    }

    // Pins MAVEN-PLUGIN-PRISTINE-10
    @Test
    void aClassDeletedFromSourcesIsDroppedAndNotResurrectedOnASubsequentRun(@TempDir Path dir)
            throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");
        String removed = "org/kekrop/it/Removed.class";
        String kept = "org/kekrop/it/Kept.class";
        writeFile(outputDirectory.resolve(removed), "compiler-original-removed");
        writeFile(outputDirectory.resolve(kept), "compiler-original-kept");

        // --- Run 1: both classes rewritten. ---
        Map<String, String> pre1 =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
        writeFile(outputDirectory.resolve(removed), "rewritten-removed");
        writeFile(outputDirectory.resolve(kept), "rewritten-kept");
        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, pre1);
        assertThat(readIndex(indexFile)).containsOnlyKeys(removed, kept);

        // --- Between runs: the source for 'removed' is deleted; a real incremental compiler run
        // removes its
        //     stale .class output too (empirically confirmed against a real maven-compiler-plugin
        // build) -
        //     no clean involved. ---
        Files.delete(outputDirectory.resolve(removed));

        // --- Run 2, no intervening clean. ---
        Map<String, String> pre2 =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
        assertThat(pre2).doesNotContainKey(removed);
        assertThat(pristineDirectory.resolve(removed)).doesNotExist();
        assertThat(readFile(outputDirectory.resolve(kept))).isEqualTo("compiler-original-kept");

        writeFile(outputDirectory.resolve(kept), "rewritten-kept"); // same rewrite re-applied
        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, pre2);

        // Not resurrected: the removed class never reappears, even after a full restore+record
        // round trip.
        assertThat(readIndex(indexFile)).containsOnlyKeys(kept);
        assertThat(pristineDirectory.resolve(removed)).doesNotExist();
    }

    // Pins MAVEN-PLUGIN-PRISTINE-11
    @Test
    void toleratesAnAbsentOutputDirectoryOnAFirstRun(@TempDir Path dir) throws IOException {
        Path outputDirectory = dir.resolve("classes"); // deliberately never created
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");

        Map<String, String> preHashes =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
        assertThat(preHashes).isEmpty();

        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, preHashes);

        if (Files.isRegularFile(indexFile)) {
            assertThat(readIndex(indexFile)).isEmpty();
        }
    }

    // Pins MAVEN-PLUGIN-PRISTINE-11
    @Test
    void toleratesAnEmptyOutputDirectoryOnAFirstRun(@TempDir Path dir) throws IOException {
        Path outputDirectory = dir.resolve("classes");
        Files.createDirectories(
                outputDirectory); // exists, but nothing has been compiled into it yet
        Path pristineDirectory = dir.resolve("kekrop/pristine");
        Path indexFile = dir.resolve("kekrop/pristine-index.properties");

        Map<String, String> preHashes =
                PristineStore.beforeGenerate(outputDirectory, pristineDirectory, indexFile);
        assertThat(preHashes).isEmpty();

        PristineStore.afterGenerate(outputDirectory, pristineDirectory, indexFile, preHashes);

        if (Files.isRegularFile(indexFile)) {
            assertThat(readIndex(indexFile)).isEmpty();
        }
    }

    private static void writeFile(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static String readFile(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    private static String sha256Of(String content) throws IOException {
        Path scratch = Files.createTempFile("pristine-store-test-", ".class");
        try {
            Files.writeString(scratch, content, StandardCharsets.UTF_8);
            return PristineStore.sha256(scratch);
        } finally {
            Files.deleteIfExists(scratch);
        }
    }

    private static void writeIndex(Path indexFile, Map<String, String> entries) throws IOException {
        Files.createDirectories(indexFile.getParent());
        Properties properties = new Properties();
        properties.setProperty("format.version", "1");
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            properties.setProperty(entry.getKey(), entry.getValue());
        }
        try (OutputStream out = Files.newOutputStream(indexFile)) {
            properties.store(out, "test fixture");
        }
    }

    private static Map<String, String> readIndex(Path indexFile) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(indexFile)) {
            properties.load(in);
        }
        Map<String, String> result = new java.util.LinkedHashMap<>();
        for (String key : properties.stringPropertyNames()) {
            if (!"format.version".equals(key)) {
                result.put(key, properties.getProperty(key));
            }
        }
        return result;
    }
}
