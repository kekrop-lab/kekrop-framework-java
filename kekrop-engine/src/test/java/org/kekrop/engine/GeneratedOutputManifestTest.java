package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The unit oracle for {@link GeneratedOutputManifest} itself — read/write round-trip, defensive
 * degradation on a missing/malformed file, the atomic-write mechanic, and {@link GeneratedOutputManifest#sha256(Path)}'s own basic contract. {@link ClassWorld}'s own
 * consumption of this manifest (the path-AND-hash trust boundary)
 * is pinned separately, end to end, by {@code KekropEngineUncleanRerunCreateClassTest}.
 */
@DisplayName(
        "GeneratedOutputManifest: read/write round-trip, defensive reads, atomic write, sha256")
class GeneratedOutputManifestTest {

    // Pins ENGINE-MANIFEST-7.
    @Test
    @DisplayName("write then read round-trips the exact path -> hash entries")
    void writeThenReadRoundTrips(@TempDir Path tempDir) throws Exception {
        Path manifestFile = tempDir.resolve("kekrop").resolve("generated-outputs-test.txt");
        Map<String, String> entries =
                Map.of(
                        "org/kekrop/it/TargetKekropSampleCreated.class", "a".repeat(64),
                        "META-INF/kekrop/openapi.json", "b".repeat(64));

        GeneratedOutputManifest.write(manifestFile, entries);
        Map<String, String> readBack = GeneratedOutputManifest.read(manifestFile);

        assertThat(readBack).isEqualTo(entries);
    }

    // Pins ENGINE-MANIFEST-6.
    @Test
    @DisplayName("reading a manifest that does not exist yet returns an empty map, never throws")
    void readingAMissingManifestReturnsEmptyMap(@TempDir Path tempDir) {
        Path manifestFile = tempDir.resolve("kekrop").resolve("does-not-exist.txt");

        assertThat(GeneratedOutputManifest.read(manifestFile)).isEmpty();
    }

    // Pins ENGINE-MANIFEST-6.
    @Test
    @DisplayName("a malformed line (no separating space) is skipped, not fatal to the whole read")
    void aMalformedLineIsSkipped(@TempDir Path tempDir) throws Exception {
        Path manifestFile = tempDir.resolve("kekrop").resolve("generated-outputs-test.txt");
        Files.createDirectories(manifestFile.getParent());
        Files.writeString(
                manifestFile,
                "not-a-valid-line-with-no-hash\n"
                        + "org/kekrop/it/Ok.class "
                        + "c".repeat(64)
                        + "\n",
                StandardCharsets.UTF_8);

        Map<String, String> entries = GeneratedOutputManifest.read(manifestFile);

        assertThat(entries).containsOnly(Map.entry("org/kekrop/it/Ok.class", "c".repeat(64)));
    }

    // Pins ENGINE-MANIFEST-6.
    @Test
    @DisplayName(
            "reading a directory instead of a file degrades to an empty map rather than throwing")
    void readingADirectoryDegradesToEmptyMap(@TempDir Path tempDir) throws Exception {
        Path manifestDir = tempDir.resolve("kekrop").resolve("a-directory-not-a-file");
        Files.createDirectories(manifestDir);

        assertThat(GeneratedOutputManifest.read(manifestDir)).isEmpty();
    }

    // Pins ENGINE-MANIFEST-7.
    @Test
    @DisplayName("write is atomic: no leftover temp file survives a successful write")
    void writeLeavesNoLeftoverTempFile(@TempDir Path tempDir) throws Exception {
        Path manifestFile = tempDir.resolve("kekrop").resolve("generated-outputs-test.txt");

        GeneratedOutputManifest.write(
                manifestFile, Map.of("org/kekrop/it/Ok.class", "d".repeat(64)));

        try (var listing = Files.list(manifestFile.getParent())) {
            List<String> names = listing.map(p -> p.getFileName().toString()).toList();
            assertThat(names).containsExactly(manifestFile.getFileName().toString());
        }
    }

    // Pins ENGINE-MANIFEST-7.
    @Test
    @DisplayName("write creates the parent directory on demand")
    void writeCreatesTheParentDirectoryOnDemand(@TempDir Path tempDir) throws Exception {
        Path manifestFile =
                tempDir.resolve("kekrop").resolve("nested").resolve("generated-outputs-test.txt");

        GeneratedOutputManifest.write(manifestFile, Map.of("x.class", "e".repeat(64)));

        assertThat(manifestFile).exists();
    }

    // Pins ENGINE-MANIFEST-9.
    @Test
    @DisplayName(
            "sha256 is deterministic and content-sensitive: same bytes hash the same, different bytes hash differently")
    void sha256IsDeterministicAndContentSensitive(@TempDir Path tempDir) throws Exception {
        Path fileA = tempDir.resolve("a.bin");
        Path fileACopy = tempDir.resolve("a-copy.bin");
        Path fileB = tempDir.resolve("b.bin");
        Files.writeString(fileA, "hello", StandardCharsets.UTF_8);
        Files.writeString(fileACopy, "hello", StandardCharsets.UTF_8);
        Files.writeString(fileB, "goodbye", StandardCharsets.UTF_8);

        String hashA = GeneratedOutputManifest.sha256(fileA);
        String hashACopy = GeneratedOutputManifest.sha256(fileACopy);
        String hashB = GeneratedOutputManifest.sha256(fileB);

        assertThat(hashA).hasSize(64).isEqualTo(hashACopy).isNotEqualTo(hashB);
    }

    // Pins ENGINE-MANIFEST-8.
    @Test
    @DisplayName(
            "manifestFileFor resolves to a sibling 'kekrop' directory of classesDir, distinct per classesDir identity")
    void manifestFileForIsASiblingDirectoryDistinctPerClassesDir(@TempDir Path tempDir) {
        Path classesDirA = tempDir.resolve("module-a").resolve("target").resolve("classes");
        Path classesDirB = tempDir.resolve("module-b").resolve("target").resolve("classes");

        Path manifestA = GeneratedOutputManifest.manifestFileFor(classesDirA);
        Path manifestB = GeneratedOutputManifest.manifestFileFor(classesDirB);

        assertThat(manifestA).isNotEqualTo(manifestB);
        assertThat(manifestA.getParent().getFileName().toString()).isEqualTo("kekrop");
        assertThat(manifestA.getParent().getParent()).isEqualTo(classesDirA.getParent());
        // Deterministic: the SAME classesDir resolves to the SAME manifest file every time (the two
        // runs
        // this whole mechanism exists for must agree on where to look).
        assertThat(GeneratedOutputManifest.manifestFileFor(classesDirA)).isEqualTo(manifestA);
    }
}
