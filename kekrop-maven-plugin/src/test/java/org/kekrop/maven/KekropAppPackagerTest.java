package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.EngineLog;
import org.kekrop.maven.KekropAppPackager.LibraryArtifact;

/**
 * Unit oracle for {@link KekropAppPackager} — the Maven-agnostic half of the
 * {@code package-app} goal, tested directly over hand-built fixture jars (mirroring {@code
 * KekropConfigExampleWriterTest}'s own "unit-test the Maven-agnostic core" style — no
 * {@code MavenProject}, no real Maven build). {@code KekropPackageAppMojo} itself is covered by the
 * {@code src/it/package-app} acceptance sandbox instead, per this module's own "test by integration, not
 * a Mojo unit test" rule.
 */
class KekropAppPackagerTest {

    /** Precedent: {@code KekropConfigExampleWriterTest}'s own {@code CapturingLog}. */
    private static final class CapturingLog implements EngineLog {
        @NotNull final List<String> infos = new ArrayList<>();

        @Override
        public void info(@NotNull String message) {
            infos.add(message);
        }

        @Override
        public void warn(@NotNull String message) {
            throw new AssertionError("this packager never warns: " + message);
        }
    }

    @NotNull
    private static Path writeFixtureJar(
            @NotNull Path dir,
            @NotNull String name,
            @Nullable Manifest manifest,
            @NotNull String entryName,
            @NotNull String entryContent)
            throws IOException {
        Path jar = dir.resolve(name);
        Manifest effective = manifest != null ? manifest : new Manifest();
        if (effective.getMainAttributes().getValue(Attributes.Name.MANIFEST_VERSION) == null) {
            effective.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        }
        try (OutputStream fileOut = Files.newOutputStream(jar);
                JarOutputStream out = new JarOutputStream(fileOut, effective)) {
            out.putNextEntry(new JarEntry(entryName));
            out.write(entryContent.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return jar;
    }

    @NotNull
    private static LibraryArtifact library(
            @NotNull Path file,
            @NotNull String groupId,
            @NotNull String artifactId,
            @NotNull String baseVersion,
            @Nullable String classifier,
            @NotNull String extension) {
        return new LibraryArtifact(file, groupId, artifactId, baseVersion, classifier, extension);
    }

    // Pins MAVEN-PLUGIN-PACKAGER-1, MAVEN-PLUGIN-PACKAGER-5
    @Test
    void writesThinJarWithRewrittenManifestAndLibClosure(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar =
                writeFixtureJar(
                        sourceDir,
                        "app-1.0.jar",
                        null,
                        "org/kekrop/it/App.class",
                        "not-real-bytecode");
        Path depAJar = writeFixtureJar(sourceDir, "dep-a.jar", null, "dep/A.txt", "a");
        Path depBJar = writeFixtureJar(sourceDir, "dep-b.jar", null, "dep/B.txt", "b");

        List<LibraryArtifact> libraries =
                List.of(
                        library(depAJar, "org.example", "dep-a", "1.0", null, "jar"),
                        library(depBJar, "org.example", "dep-b", "2.0", "linux-x86_64", "jar"));

        Path outputDirectory = dir.resolve("app");
        CapturingLog log = new CapturingLog();
        KekropAppPackager.packageApp(
                mainJar, "org.kekrop.it.App", "app-1.0", outputDirectory, dir, libraries, log);

        Path libDir = outputDirectory.resolve("lib");
        assertThat(libDir.resolve("org.example-dep-a-1.0.jar")).exists();
        assertThat(libDir.resolve("org.example-dep-b-2.0-linux-x86_64.jar")).exists();
        try (Stream<Path> children = Files.list(libDir)) {
            assertThat(children.toList()).hasSize(2);
        }

        Path appJar = outputDirectory.resolve("app-1.0.jar");
        assertThat(appJar).exists();
        try (JarFile jarFile = new JarFile(appJar.toFile())) {
            Attributes attrs = jarFile.getManifest().getMainAttributes();
            assertThat(attrs.getValue(Attributes.Name.MAIN_CLASS)).isEqualTo("org.kekrop.it.App");
            assertThat(attrs.getValue(Attributes.Name.CLASS_PATH))
                    .isEqualTo(
                            "lib/org.example-dep-a-1.0.jar lib/org.example-dep-b-2.0-linux-x86_64.jar");
            assertThat(jarFile.getEntry("org/kekrop/it/App.class")).isNotNull();
        }
        assertThat(log.infos).hasSize(1);
    }

    @NotNull
    private static Path writeJar(
            @NotNull Path dir, @NotNull String name, @NotNull String... entryNames)
            throws IOException {
        Path jar = dir.resolve(name);
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        try (OutputStream fileOut = Files.newOutputStream(jar);
                JarOutputStream out = new JarOutputStream(fileOut, manifest)) {
            for (String entryName : entryNames) {
                out.putNextEntry(new JarEntry(entryName));
                out.write("not-real-bytecode".getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return jar;
    }

    /**
     * Packages with the given arguments, asserts it fails, and returns the failure message. The
     * packager's present exception for a bad configuration is {@link IllegalArgumentException}
     * (the containment guard on {@code outputDirectory}, which the Mojo maps to a
     * {@code MojoExecutionException}); an absent main class is assumed to be reported the same way.
     */
    @NotNull
    private static String packagingRejects(
            @NotNull Path mainJar,
            @NotNull String mainClass,
            @NotNull Path outputDirectory,
            @NotNull Path projectBaseDirectory,
            @NotNull List<LibraryArtifact> libraries) {
        Throwable thrown =
                catchThrowable(() ->
                        KekropAppPackager.packageApp(
                                mainJar,
                                mainClass,
                                "app",
                                outputDirectory,
                                projectBaseDirectory,
                                libraries,
                                new CapturingLog()));
        assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
        return Objects.requireNonNull(thrown.getMessage());
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3, MAVEN-PLUGIN-PACKAGER-1
    @Test
    void absentMainClassFailsNamingTheConfiguredValueAndWritesNothing(@TempDir Path dir)
            throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "org/kekrop/it/Other.class");
        Path depJar = writeJar(sourceDir, "dep.jar", "org/example/Dep.class");
        Path outputDirectory = dir.resolve("app");

        String message =
                packagingRejects(
                        mainJar,
                        "org.kekrop.it.Missing",
                        outputDirectory,
                        dir,
                        List.of(library(depJar, "org.example", "dep", "1.0", null, "jar")));

        assertThat(message).contains("org.kekrop.it.Missing");
        assertThat(outputDirectory).doesNotExist();
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3, MAVEN-PLUGIN-PACKAGER-1
    @Test
    void absentMainClassLeavesTheOutputDirectoryOfAnEarlierRunUntouched(@TempDir Path dir)
            throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "org/kekrop/it/Other.class");
        Path outputDirectory = dir.resolve("app");
        Path earlierLib = outputDirectory.resolve("lib").resolve("earlier-run.jar");
        Path earlierAppJar = outputDirectory.resolve("app.jar");
        Files.createDirectories(earlierLib.getParent());
        Files.writeString(earlierLib, "earlier lib");
        Files.writeString(earlierAppJar, "earlier app jar");

        packagingRejects(mainJar, "org.kekrop.it.Missing", outputDirectory, dir, List.of());

        assertThat(earlierLib).hasContent("earlier lib");
        assertThat(earlierAppJar).hasContent("earlier app jar");
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void sameSimpleNameInAnotherPackageIsNamedInTheMessage(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "org/kekrop/it/real/App.class");

        String message =
                packagingRejects(mainJar, "org.kekrop.it.App", dir.resolve("app"), dir, List.of());

        // The configured value is cut out first, so only the hint can satisfy the second check.
        assertThat(message).contains("org.kekrop.it.App");
        assertThat(message.replace("org.kekrop.it.App", "")).contains("org.kekrop.it.real.App");
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void sameSimpleNameInTheDefaultPackageIsNamedInTheMessage(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "Launcher.class");

        String message =
                packagingRejects(
                        mainJar, "com.example.Launcher", dir.resolve("app"), dir, List.of());

        // The configured value is cut out first, so only the hint can satisfy the second check.
        assertThat(message).contains("com.example.Launcher");
        assertThat(message.replace("com.example.Launcher", "")).contains("Launcher");
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void mainClassInTheProjectJarPasses(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "com/example/Main.class");
        Path outputDirectory = dir.resolve("app");

        KekropAppPackager.packageApp(
                mainJar,
                "com.example.Main",
                "app",
                outputDirectory,
                dir,
                List.of(),
                new CapturingLog());

        assertThat(outputDirectory.resolve("app.jar")).exists();
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void mainClassOnlyInAPackagedLibraryPasses(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "com/example/Other.class");
        Path depJar = writeJar(sourceDir, "dep.jar", "org/example/lib/Entry.class");
        Path outputDirectory = dir.resolve("app");

        KekropAppPackager.packageApp(
                mainJar,
                "org.example.lib.Entry",
                "app",
                outputDirectory,
                dir,
                List.of(library(depJar, "org.example", "dep", "1.0", null, "jar")),
                new CapturingLog());

        assertThat(outputDirectory.resolve("app.jar")).exists();
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void aClassWithoutAMainMethodPasses(@TempDir Path dir) throws Exception {
        // The fixture entry holds no valid class bytes at all, so no main method can be found:
        // only the existence of the class file is checked.
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "com/example/NoMain.class");
        Path outputDirectory = dir.resolve("app");

        KekropAppPackager.packageApp(
                mainJar,
                "com.example.NoMain",
                "app",
                outputDirectory,
                dir,
                List.of(),
                new CapturingLog());

        assertThat(outputDirectory.resolve("app.jar")).exists();
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void aNestedClassGivenByItsBinaryNamePasses(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "com/example/App$Main.class");
        Path outputDirectory = dir.resolve("app");

        KekropAppPackager.packageApp(
                mainJar,
                "com.example.App$Main",
                "app",
                outputDirectory,
                dir,
                List.of(),
                new CapturingLog());

        assertThat(outputDirectory.resolve("app.jar")).exists();
    }

    private static void assertPackages(
            @NotNull Path dir,
            @NotNull Path mainJar,
            @NotNull String mainClass,
            @NotNull List<LibraryArtifact> libraries)
            throws Exception {
        Path outputDirectory = dir.resolve("app");
        KekropAppPackager.packageApp(
                mainJar, mainClass, "app", outputDirectory, dir, libraries, new CapturingLog());
        assertThat(outputDirectory.resolve("app.jar")).exists();
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void aMainClassInALibraryWithANonJarExtensionPasses(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "com/example/Other.class");
        Path depJar = writeJar(sourceDir, "dep.ejb3", "com/example/Main.class");

        assertPackages(
                dir,
                mainJar,
                "com.example.Main",
                List.of(library(depJar, "org.example", "dep", "1.0", null, "ejb3")));
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void anUnreadableLibraryHoldsNoClassAndDoesNotStopTheBuild(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "com/example/Main.class");
        Path notAZip = sourceDir.resolve("dep.txt");
        Files.writeString(notAZip, "plain text");

        assertPackages(
                dir,
                mainJar,
                "com.example.Main",
                List.of(library(notAZip, "org.example", "dep", "1.0", null, "txt")));
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void aMultiReleaseCopyOfTheMainClassPasses(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "META-INF/versions/9/com/example/Main.class");

        assertPackages(dir, mainJar, "com.example.Main", List.of());
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void aNonNumericVersionDirectoryIsNotAMultiReleaseCopy(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "META-INF/versions/x/com/example/Main.class");

        packagingRejects(mainJar, "com.example.Main", dir.resolve("app"), dir, List.of());
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void aVersionedCopyInAnotherPackageIsNotTheMainClass(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "META-INF/versions/9/other/Main.class");

        packagingRejects(mainJar, "com.example.Main", dir.resolve("app"), dir, List.of());
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void theSameNameHintIgnoresEntriesUnderMetaInf(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "META-INF/versions/9/com/x/Main.class");

        String message =
                packagingRejects(mainJar, "com.example.Main", dir.resolve("app"), dir, List.of());

        assertThat(message).doesNotContain("META-INF.versions");
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void aMainClassWrittenWithSlashesPasses(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "com/example/Main.class");

        assertPackages(dir, mainJar, "com/example/Main", List.of());
    }

    // Pins MAVEN-PLUGIN-PACKAGING-3
    @Test
    void aMainClassWithSurroundingWhitespacePasses(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar = writeJar(sourceDir, "app.jar", "com/example/Main.class");

        assertPackages(dir, mainJar, " com.example.Main ", List.of());
    }

    // Pins MAVEN-PLUGIN-PACKAGER-5
    @Test
    void keepsOtherOriginalManifestAttributesAndNeverModifiesTheSourceJar(@TempDir Path dir)
            throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes()
                .put(new Attributes.Name("Implementation-Title"), "kekrop-it-app");
        Path mainJar =
                writeFixtureJar(
                        sourceDir, "app.jar", manifest, "org/kekrop/it/App.class", "content");
        byte[] originalBytes = Files.readAllBytes(mainJar);

        Path outputDirectory = dir.resolve("app");
        KekropAppPackager.packageApp(
                mainJar,
                "org.kekrop.it.App",
                "app",
                outputDirectory,
                dir,
                List.of(),
                new CapturingLog());

        assertThat(Files.readAllBytes(mainJar)).isEqualTo(originalBytes);

        try (JarFile jarFile = new JarFile(outputDirectory.resolve("app.jar").toFile())) {
            Attributes attrs = jarFile.getManifest().getMainAttributes();
            assertThat(attrs.getValue("Implementation-Title")).isEqualTo("kekrop-it-app");
            assertThat(attrs.getValue(Attributes.Name.MAIN_CLASS)).isEqualTo("org.kekrop.it.App");
        }
    }

    // Pins MAVEN-PLUGIN-PACKAGER-6
    @Test
    void noLibrariesRemovesAClassPathTheOriginalManifestCarried(@TempDir Path dir)
            throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, "inherited/old.jar");
        Path mainJar =
                writeFixtureJar(
                        sourceDir, "app.jar", manifest, "org/kekrop/it/App.class", "content");

        Path outputDirectory = dir.resolve("app");
        KekropAppPackager.packageApp(
                mainJar,
                "org.kekrop.it.App",
                "app",
                outputDirectory,
                dir,
                List.of(),
                new CapturingLog());

        try (JarFile jarFile = new JarFile(outputDirectory.resolve("app.jar").toFile())) {
            assertThat(
                            jarFile.getManifest()
                                    .getMainAttributes()
                                    .getValue(Attributes.Name.CLASS_PATH))
                    .isNull();
        }
    }

    // Pins MAVEN-PLUGIN-PACKAGER-7
    @Test
    void rerunWithoutCleanDropsARemovedDependencyAndReproducesTheIdenticalTree(@TempDir Path dir)
            throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar =
                writeFixtureJar(sourceDir, "app.jar", null, "org/kekrop/it/App.class", "content");
        Path depJar = writeFixtureJar(sourceDir, "dep.jar", null, "dep.txt", "dep");
        LibraryArtifact dep = library(depJar, "org.example", "dep", "1.0", null, "jar");

        Path outputDirectory = dir.resolve("app");
        KekropAppPackager.packageApp(
                mainJar,
                "org.kekrop.it.App",
                "app",
                outputDirectory,
                dir,
                List.of(dep),
                new CapturingLog());
        assertThat(outputDirectory.resolve("lib").resolve("org.example-dep-1.0.jar")).exists();

        // Second run: the dependency was removed from the (hypothetical) pom - no libraries at all
        // now.
        KekropAppPackager.packageApp(
                mainJar,
                "org.kekrop.it.App",
                "app",
                outputDirectory,
                dir,
                List.of(),
                new CapturingLog());

        assertThat(outputDirectory.resolve("lib").resolve("org.example-dep-1.0.jar"))
                .doesNotExist();
        try (Stream<Path> children = Files.list(outputDirectory.resolve("lib"))) {
            assertThat(children.toList()).isEmpty();
        }
        try (JarFile jarFile = new JarFile(outputDirectory.resolve("app.jar").toFile())) {
            assertThat(
                            jarFile.getManifest()
                                    .getMainAttributes()
                                    .getValue(Attributes.Name.CLASS_PATH))
                    .isNull();
        }
    }

    // Pins MAVEN-PLUGIN-PACKAGER-4
    @Test
    void twoLibrariesMappingToTheSameFileNameFailFast(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar =
                writeFixtureJar(sourceDir, "app.jar", null, "org/kekrop/it/App.class", "content");
        Path depJar1 = writeFixtureJar(sourceDir, "dep1.jar", null, "one.txt", "one");
        Path depJar2 = writeFixtureJar(sourceDir, "dep2.jar", null, "two.txt", "two");
        List<LibraryArtifact> libraries =
                List.of(
                        library(depJar1, "org.example", "dep", "1.0", null, "jar"),
                        library(depJar2, "org.example", "dep", "1.0", null, "jar"));

        assertThatThrownBy(() ->
                        KekropAppPackager.packageApp(
                                mainJar,
                                "org.kekrop.it.App",
                                "app",
                                dir.resolve("app"),
                                dir,
                                libraries,
                                new CapturingLog()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("lib/org.example-dep-1.0.jar")
                .hasMessageContaining(depJar1.toString())
                .hasMessageContaining(depJar2.toString());
        // Nothing was copied: the collision is caught before the first library is written.
        try (Stream<Path> children = Files.list(dir.resolve("app").resolve("lib"))) {
            assertThat(children.toList()).isEmpty();
        }
    }

    // Pins MAVEN-PLUGIN-PACKAGER-9
    @Test
    void outputDirectoryEqualToBasedirIsRefused(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar =
                writeFixtureJar(sourceDir, "app.jar", null, "org/kekrop/it/App.class", "content");
        Path basedir = dir.resolve("project");
        Files.createDirectory(basedir);

        assertThatThrownBy(() ->
                        KekropAppPackager.packageApp(
                                mainJar,
                                "org.kekrop.it.App",
                                "app",
                                basedir,
                                basedir,
                                List.of(),
                                new CapturingLog()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("project base directory")
                .hasMessageContaining(basedir.toString());
    }

    // Pins MAVEN-PLUGIN-PACKAGER-9
    @Test
    void outputDirectoryAsAncestorOfBasedirIsRefused(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar =
                writeFixtureJar(sourceDir, "app.jar", null, "org/kekrop/it/App.class", "content");
        Path basedir = dir.resolve("project");
        Files.createDirectory(basedir);

        assertThatThrownBy(() ->
                        KekropAppPackager.packageApp(
                                mainJar,
                                "org.kekrop.it.App",
                                "app",
                                dir,
                                basedir,
                                List.of(),
                                new CapturingLog()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("project base directory")
                .hasMessageContaining(basedir.toString());
    }

    // Pins MAVEN-PLUGIN-PACKAGER-9
    @Test
    void outputDirectoryInsideTargetIsAllowed(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar =
                writeFixtureJar(sourceDir, "app.jar", null, "org/kekrop/it/App.class", "content");
        Path basedir = dir.resolve("project");
        Files.createDirectory(basedir);
        Path outputDirectory = basedir.resolve("target").resolve("app");

        KekropAppPackager.packageApp(
                mainJar,
                "org.kekrop.it.App",
                "app",
                outputDirectory,
                basedir,
                List.of(),
                new CapturingLog());

        assertThat(outputDirectory.resolve("app.jar")).exists();
    }

    // Pins MAVEN-PLUGIN-PACKAGER-9
    @Test
    void outputDirectorySiblingOutsideBasedirIsAllowed(@TempDir Path dir) throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar =
                writeFixtureJar(sourceDir, "app.jar", null, "org/kekrop/it/App.class", "content");
        Path basedir = dir.resolve("project");
        Files.createDirectory(basedir);
        Path outputDirectory = dir.resolve("elsewhere").resolve("app");

        KekropAppPackager.packageApp(
                mainJar,
                "org.kekrop.it.App",
                "app",
                outputDirectory,
                basedir,
                List.of(),
                new CapturingLog());

        assertThat(outputDirectory.resolve("app.jar")).exists();
    }

    // Pins MAVEN-PLUGIN-PACKAGER-2
    @Test
    void libraryFileNameOmitsAnAbsentClassifierAndKeepsOneWhenPresent() {
        Path fixtureFile = Path.of("x");
        LibraryArtifact withoutClassifier = library(fixtureFile, "g", "a", "1.0", null, "jar");
        LibraryArtifact withBlankClassifier = library(fixtureFile, "g", "a", "1.0", "  ", "jar");
        LibraryArtifact withClassifier = library(fixtureFile, "g", "a", "1.0", "sources", "jar");

        assertThat(KekropAppPackager.libraryFileName(withoutClassifier)).isEqualTo("g-a-1.0.jar");
        assertThat(KekropAppPackager.libraryFileName(withBlankClassifier)).isEqualTo("g-a-1.0.jar");
        assertThat(KekropAppPackager.libraryFileName(withClassifier))
                .isEqualTo("g-a-1.0-sources.jar");
    }

    // Pins MAVEN-PLUGIN-PACKAGER-8
    @Test
    void encodesSpaceAsPercentTwentyInAClassPathEntry() {
        assertThat(KekropAppPackager.encodeClassPathEntry("lib/my file.jar"))
                .isEqualTo("lib/my%20file.jar");
    }

    // Pins MAVEN-PLUGIN-PACKAGER-8
    @Test
    void encodingLeavesAnAlreadySafeEntryUnchanged() {
        assertThat(KekropAppPackager.encodeClassPathEntry("lib/org.example-dep-1.0.jar"))
                .isEqualTo("lib/org.example-dep-1.0.jar");
    }

    // Pins MAVEN-PLUGIN-PACKAGER-10
    @Test
    void aLongClassPathIsWrappedTransparentlyByManifestAndReadsBackUnwrapped(@TempDir Path dir)
            throws Exception {
        Path sourceDir = Files.createDirectory(dir.resolve("source"));
        Path mainJar =
                writeFixtureJar(sourceDir, "app.jar", null, "org/kekrop/it/App.class", "content");

        // Enough libraries that the resulting Class-Path line exceeds Manifest's own 72-byte wrap
        // width,
        // proving this class relies on java.util.jar.Manifest for wrapping rather than slicing it
        // itself.
        List<LibraryArtifact> libraries = new ArrayList<>();
        List<String> expectedEntries = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String artifactId = "a-fairly-long-dependency-artifact-id-number-" + i;
            Path depJar = writeFixtureJar(sourceDir, "dep" + i + ".jar", null, "d.txt", "d");
            libraries.add(library(depJar, "org.example", artifactId, "1.0", null, "jar"));
            expectedEntries.add("lib/org.example-" + artifactId + "-1.0.jar");
        }
        String expectedClassPath = String.join(" ", expectedEntries.stream().sorted().toList());

        Path outputDirectory = dir.resolve("app");
        KekropAppPackager.packageApp(
                mainJar,
                "org.kekrop.it.App",
                "app",
                outputDirectory,
                dir,
                libraries,
                new CapturingLog());

        try (JarFile jarFile = new JarFile(outputDirectory.resolve("app.jar").toFile())) {
            // The RAW manifest entry bytes must actually be folded into <=72-byte lines (proving
            // Manifest's own wrapping ran, never a hand-sliced string), while the value the
            // Attributes API
            // hands back must read back as one unwrapped logical line, unequal to the folded raw
            // form.
            byte[] manifestBytes;
            try (InputStream manifestIn =
                    jarFile.getInputStream(jarFile.getEntry(JarFile.MANIFEST_NAME))) {
                manifestBytes = manifestIn.readAllBytes();
            }
            String rawManifest = new String(manifestBytes, StandardCharsets.UTF_8);
            for (String line : rawManifest.split("\r\n")) {
                assertThat(line.length()).isLessThanOrEqualTo(72);
            }
            assertThat(rawManifest).doesNotContain(expectedClassPath);

            String classPath =
                    jarFile.getManifest().getMainAttributes().getValue(Attributes.Name.CLASS_PATH);
            assertThat(classPath).isEqualTo(expectedClassPath);
        }
    }
}
