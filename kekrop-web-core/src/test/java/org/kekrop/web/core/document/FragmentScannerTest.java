package org.kekrop.web.core.document;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Exercises {@link FragmentScanner} against a purpose-built {@link ClassLoader} serving a
 * test-scoped {@code META-INF/kekrop/openapi} resource root — precedent: {@code
 * KekropDatabaseRegistrarDiscoveryTest}'s own {@code SingleServiceClassLoader} — so both classpath
 * shapes a real deployment produces ({@code file:}, an exploded classes directory; {@code jar:}, a
 * packaged jar) are proven directly rather than assumed.
 *
 * <p>Pins {@code WEB-CORE-DOCUMENT-5}.
 */
class FragmentScannerTest {

    private static final String RESOURCE_PREFIX = "META-INF/kekrop/openapi/";
    private static final String FRAGMENT_JSON =
            """
            {"paths": {"/users": {"get": {"operationId": "list-users"}}}}\
            """;

    @Test
    void scanningAnExplodedClassesDirectoryFindsEveryFragment(@TempDir Path tempDir)
            throws IOException {
        Path fragmentDir = tempDir.resolve("META-INF/kekrop/openapi/com/example");
        Files.createDirectories(fragmentDir);
        Path fragmentFile = fragmentDir.resolve("UserController.get.json");
        Files.writeString(fragmentFile, FRAGMENT_JSON, StandardCharsets.UTF_8);

        URL directoryRoot = tempDir.resolve("META-INF/kekrop/openapi").toUri().toURL();
        ClassLoader loader = singleResourceClassLoader(directoryRoot);

        List<Fragment> fragments = FragmentScanner.scan(loader, RESOURCE_PREFIX);

        assertThat(fragments).hasSize(1);
        assertThat(fragments.getFirst().name())
                .isEqualTo("META-INF/kekrop/openapi/com/example/UserController.get.json");
        assertThat(new String(fragments.getFirst().content(), StandardCharsets.UTF_8))
                .isEqualTo(FRAGMENT_JSON);
    }

    @Test
    void scanningAPackagedJarFindsEveryFragment(@TempDir Path tempDir) throws IOException {
        Path jarPath = tempDir.resolve("fragments.jar");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(jarPath))) {
            jar.putNextEntry(
                    new JarEntry("META-INF/kekrop/openapi/com/example/UserController.get.json"));
            jar.write(FRAGMENT_JSON.getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }

        URL jarRoot = URI.create("jar:" + jarPath.toUri() + "!/META-INF/kekrop/openapi").toURL();
        ClassLoader loader = singleResourceClassLoader(jarRoot);

        List<Fragment> fragments = FragmentScanner.scan(loader, RESOURCE_PREFIX);

        assertThat(fragments).hasSize(1);
        assertThat(fragments.getFirst().name())
                .isEqualTo("META-INF/kekrop/openapi/com/example/UserController.get.json");
        assertThat(new String(fragments.getFirst().content(), StandardCharsets.UTF_8))
                .isEqualTo(FRAGMENT_JSON);
    }

    @Test
    void noMatchingClasspathRootProducesNoFragments() {
        ClassLoader loader =
                new ClassLoader(FragmentScannerTest.class.getClassLoader()) {
                    @Override
                    public @NotNull Enumeration<URL> getResources(String name) {
                        return Collections.emptyEnumeration();
                    }
                };

        List<Fragment> fragments = FragmentScanner.scan(loader, RESOURCE_PREFIX);

        assertThat(fragments).isEmpty();
    }

    @NotNull
    private static ClassLoader singleResourceClassLoader(@NotNull URL resourceRoot) {
        return new SingleResourceClassLoader(
                FragmentScannerTest.class.getClassLoader(),
                "META-INF/kekrop/openapi",
                resourceRoot);
    }

    /**
     * A class loader that serves a single, caller-supplied URL for one resource-lookup name and
     * otherwise delegates — the identical shape {@code KekropDatabaseRegistrarDiscoveryTest}'s own
     * {@code SingleServiceClassLoader} already uses for a {@code META-INF/services} lookup.
     */
    private static final class SingleResourceClassLoader extends ClassLoader {
        private final @NotNull String resourceName;
        private final @NotNull URL resourceUrl;

        SingleResourceClassLoader(
                @NotNull ClassLoader parent,
                @NotNull String resourceName,
                @NotNull URL resourceUrl) {
            super(parent);
            this.resourceName = resourceName;
            this.resourceUrl = resourceUrl;
        }

        @Override
        public @NotNull Enumeration<URL> getResources(String name) {
            if (resourceName.equals(name)) {
                return Collections.enumeration(Collections.singletonList(resourceUrl));
            }
            return Collections.emptyEnumeration();
        }
    }

    @Test
    void aClasspathRootWithAnyOtherProtocolIsAnApiDocumentMergeException() throws Exception {
        URL foreign = URI.create("http://example.invalid/META-INF/kekrop/openapi").toURL();

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        FragmentScanner.scan(singleResourceClassLoader(foreign), RESOURCE_PREFIX))
                .isInstanceOf(ApiDocumentMergeException.class);
    }

    @Test
    void anUnreadableJarIsAnApiDocumentMergeException(@TempDir Path tempDir) throws Exception {
        URL missingJar =
                URI.create(
                                "jar:"
                                        + tempDir.resolve("missing.jar").toUri()
                                        + "!/META-INF/kekrop/openapi")
                        .toURL();

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        FragmentScanner.scan(
                                singleResourceClassLoader(missingJar), RESOURCE_PREFIX))
                .isInstanceOf(ApiDocumentMergeException.class);
    }
}
