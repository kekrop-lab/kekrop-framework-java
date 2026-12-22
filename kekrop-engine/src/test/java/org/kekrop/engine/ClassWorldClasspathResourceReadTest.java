package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The unit oracle for {@link Context#readClasspathResources(String)}, pinned against the engine-internal
 * {@link ClassWorld}: it finds a resource in a dependency jar and in a dependency output directory, names the
 * classpath entry, skips the project's own compiled-output folder and never searches the loader's parents.
 */
@DisplayName(
        "ClassWorld.readClasspathResources: reads a resource from the dependency classpath entries")
class ClassWorldClasspathResourceReadTest {

    private static final String RESOURCE = "META-INF/kekrop/sample.txt";

    @Test
    // Pins ENGINE-RESOURCE-20, ENGINE-RESOURCE-16.
    @DisplayName("finds the resource in a jar and in a directory and names each classpath entry")
    void findsJarAndDirectoryEntries(@TempDir Path temp) throws IOException {
        // Arrange.
        Path jar = temp.resolve("dep-a-1.0.jar");
        writeJar(jar, "from-jar");
        Path directory = temp.resolve("dep-b").resolve("classes");
        write(directory.resolve(RESOURCE), "from-directory");
        Path classesDir = Files.createDirectories(temp.resolve("own").resolve("classes"));

        try (URLClassLoader loader =
                new URLClassLoader(
                        new URL[] {jar.toUri().toURL(), directory.toUri().toURL()}, null)) {
            ClassWorld world = new ClassWorld(classesDir, EngineLog.console(), loader);

            // Act.
            List<ClasspathResource> found = world.readClasspathResources(RESOURCE);

            // Assert.
            assertThat(found).hasSize(2);
            assertThat(found.get(0).origin()).isEqualTo(jar.toString());
            assertThat(new String(found.get(0).content(), StandardCharsets.UTF_8))
                    .isEqualTo("from-jar");
            assertThat(found.get(1).origin()).isEqualTo(directory.toString());
            assertThat(new String(found.get(1).content(), StandardCharsets.UTF_8))
                    .isEqualTo("from-directory");
        }
    }

    @Test
    // Pins ENGINE-RESOURCE-20.
    @DisplayName("skips the project's own compiled-output folder even when it is on the classpath")
    void skipsOwnCompiledOutput(@TempDir Path temp) throws IOException {
        // Arrange.
        Path classesDir = temp.resolve("own").resolve("classes");
        write(classesDir.resolve(RESOURCE), "own");

        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {classesDir.toUri().toURL()}, null)) {
            ClassWorld world = new ClassWorld(classesDir, EngineLog.console(), loader);

            // Act + Assert.
            assertThat(world.readClasspathResources(RESOURCE)).isEmpty();
        }
    }

    @Test
    // Pins ENGINE-RESOURCE-21.
    @DisplayName("never searches the parent of the project classpath loader")
    void doesNotSearchParents(@TempDir Path temp) throws IOException {
        // Arrange.
        Path parentDir = temp.resolve("tooling");
        write(parentDir.resolve(RESOURCE), "tooling");
        Path classesDir = Files.createDirectories(temp.resolve("own"));

        try (URLClassLoader parent =
                        new URLClassLoader(new URL[] {parentDir.toUri().toURL()}, null);
                URLClassLoader leaf = new URLClassLoader(new URL[0], parent)) {
            ClassWorld world = new ClassWorld(classesDir, EngineLog.console(), leaf);

            // Act + Assert.
            assertThat(world.readClasspathResources(RESOURCE)).isEmpty();
        }
    }

    @Test
    // Pins ENGINE-RESOURCE-20.
    @DisplayName("returns an empty list when no classpath was supplied")
    void emptyWithoutClasspath(@TempDir Path classesDir) {
        assertThat(new ClassWorld(classesDir).readClasspathResources(RESOURCE)).isEmpty();
    }

    @Test
    // Pins ENGINE-RESOURCE-22.
    @DisplayName("rejects a blank, absolute or escaping path")
    void rejectsInvalidPaths(@TempDir Path classesDir) {
        ClassWorld world = new ClassWorld(classesDir);

        assertThatThrownBy(() -> world.readClasspathResources(" "))
                .isInstanceOf(EngineException.class);
        assertThatThrownBy(() -> world.readClasspathResources("/META-INF/x"))
                .isInstanceOf(EngineException.class);
        assertThatThrownBy(() -> world.readClasspathResources("META-INF/../x"))
                .isInstanceOf(EngineException.class);
    }

    @Test
    // Pins ENGINE-RESOURCE-21.
    @DisplayName(
            "fails clearly for a class loader that is not a URLClassLoader instead of walking its parents")
    void failsForANonUrlClassLoader(@TempDir Path classesDir) {
        ClassLoader plain = new ClassLoader(getClass().getClassLoader()) {};
        ClassWorld world = new ClassWorld(classesDir, EngineLog.console(), plain);

        assertThatThrownBy(() -> world.readClasspathResources(RESOURCE))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("not a URLClassLoader");
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static void writeJar(Path jar, String content) throws IOException {
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream jarOut = new JarOutputStream(out)) {
            jarOut.putNextEntry(new JarEntry(RESOURCE));
            jarOut.write(content.getBytes(StandardCharsets.UTF_8));
            jarOut.closeEntry();
        }
    }
}
