package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Oracle for the Maven-agnostic handler class-loader seam.
 *
 * <p>The seam under test is a tiny static factory that composes the handler class-loader layer from
 * resolved jar {@link Path}s (no Maven API, no {@code MavenProject}, no Mockito — a pure POJO boundary):
 *
 * <pre>{@code
 * static URLClassLoader newHandlerLayer(@NotNull List<Path> handlerJars, @NotNull ClassLoader parent)
 *         throws IOException
 * }</pre>
 *
 * <p>Contract asserted here:
 * <ol>
 *   <li>the composed loader's {@code getURLs()} are exactly the input jars, in order;</li>
 *   <li>its {@code getParent()} is the passed-in parent;</li>
 *   <li>delegation is parent-first: a class present ONLY in a handler jar loads through the composed
 *       loader, while a class present in the parent delegates up to the parent (asserted by loader
 *       identity).</li>
 * </ol>
 *
 * <p>Real Aether resolution against a repository is deliberately out of scope here — it is an
 * infrastructure boundary proven by the end-to-end integration build, per the module's "test by
 * integration, not a Mojo unit test" rule.
 */
class HandlerRealmComposerTest {

    // Pins MAVEN-PLUGIN-DISCOVERY-13
    @Test
    void composedLoaderExposesTheHandlerJarsAsUrlsInInputOrder(@TempDir Path dir) throws Exception {
        Path first = emptyJar(dir, "handler-a.jar");
        Path second = emptyJar(dir, "handler-b.jar");
        Path third = emptyJar(dir, "handler-c.jar");

        try (URLClassLoader layer =
                HandlerRealmComposer.newHandlerLayer(
                        List.of(first, second, third), parentLoader())) {

            // Round-trip each URL back to a Path so the assertion is independent of the exact file:
            // URL
            // idiom the implementation uses (Path.toUri() yields file:///, File.toURI() yields
            // file:/); both name
            // the same jar, and order is what the contract fixes.
            List<Path> exposed = new ArrayList<>();
            for (URL url : layer.getURLs()) {
                exposed.add(Path.of(url.toURI()));
            }

            assertThat(exposed).containsExactly(first, second, third);
        }
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-13
    @Test
    void composedLoaderParentIsTheGivenLoader(@TempDir Path dir) throws IOException {
        Path handlerJar = emptyJar(dir, "handler.jar");

        try (URLClassLoader parent = new URLClassLoader(new URL[0], parentLoader());
                URLClassLoader layer =
                        HandlerRealmComposer.newHandlerLayer(List.of(handlerJar), parent)) {

            assertThat(layer.getParent()).isSameAs(parent);
        }
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-13
    @Test
    void delegationIsParentFirstAcrossTheComposedLayerAndItsParent(@TempDir Path dir)
            throws Exception {
        assumeTrue(
                ToolProvider.getSystemJavaCompiler() != null,
                "A JDK (system Java compiler) is required to fabricate loadable test classes");

        // A class that lives ONLY on the handler layer, and a distinct class visible through the
        // parent.
        Path handlerJar = jarWithCompiledClass(dir, "handler", "only.InHandler");
        Path parentJar = jarWithCompiledClass(dir, "parent", "up.InParent");

        try (URLClassLoader parent =
                        new URLClassLoader(new URL[] {parentJar.toUri().toURL()}, parentLoader());
                URLClassLoader layer =
                        HandlerRealmComposer.newHandlerLayer(List.of(handlerJar), parent)) {

            Class<?> handlerOnly = layer.loadClass("only.InHandler");
            Class<?> fromParent = layer.loadClass("up.InParent");

            // Handler-only class resolves in the composed layer; the parent class delegates up to
            // parent.
            assertThat(handlerOnly.getClassLoader()).isSameAs(layer);
            assertThat(fromParent.getClassLoader()).isSameAs(parent);
        }
    }

    /** The test class's own loader — a stable, non-null parent for the composed layer. */
    private ClassLoader parentLoader() {
        return getClass().getClassLoader();
    }

    /**
     * Fabricates a realistic, non-empty jar with a single dummy class entry. The bytes need not be a
     * valid class here — these jars are only inspected for their URLs / parent, never classloaded.
     */
    private static Path emptyJar(Path dir, String jarName) throws IOException {
        Path jar = dir.resolve(jarName);
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream jos = new JarOutputStream(out)) {
            jos.putNextEntry(new JarEntry("com/example/Dummy.class"));
            jos.write(new byte[] {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
            jos.closeEntry();
        }
        return jar;
    }

    /**
     * Compiles a trivial {@code public class} named {@code fqcn} with the system Java compiler and packs
     * the resulting {@code .class} into a jar under {@code dir}, so it is genuinely loadable through a
     * {@link URLClassLoader}. {@code fqcn} MUST carry a package segment.
     */
    private static Path jarWithCompiledClass(Path dir, String jarBaseName, String fqcn)
            throws IOException {
        Path work = Files.createTempDirectory(dir, jarBaseName + "-work");
        int lastDot = fqcn.lastIndexOf('.');
        String packageName = fqcn.substring(0, lastDot);
        String simpleName = fqcn.substring(lastDot + 1);

        Path sourceFile = work.resolve(fqcn.replace('.', '/') + ".java");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(
                sourceFile,
                "package " + packageName + ";\npublic class " + simpleName + " {}\n",
                StandardCharsets.UTF_8);

        Path classesOut = work.resolve("classes");
        Files.createDirectories(classesOut);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int result =
                compiler.run(null, null, null, "-d", classesOut.toString(), sourceFile.toString());
        if (result != 0) {
            throw new IOException("Failed to compile test fixture class '" + fqcn + "'");
        }

        String entryName = fqcn.replace('.', '/') + ".class";
        byte[] classBytes = Files.readAllBytes(classesOut.resolve(entryName));
        Path jar = dir.resolve(jarBaseName + ".jar");
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream jos = new JarOutputStream(out)) {
            jos.putNextEntry(new JarEntry(entryName));
            jos.write(classBytes);
            jos.closeEntry();
        }
        return jar;
    }
}
