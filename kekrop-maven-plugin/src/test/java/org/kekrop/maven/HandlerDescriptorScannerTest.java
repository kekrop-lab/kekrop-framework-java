package org.kekrop.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Oracle for the Maven-agnostic descriptor scanner.
 *
 * <p>The scanner is a plain POJO that takes jar {@link Path}s (no Maven API, no ClassLoader): it reads
 * each jar as data, looks for the descriptor {@code META-INF/kekrop/handler.properties} carrying
 * the single {@code handler = groupId:artifactId:version} key, parses the coordinates, and returns a
 * de-duplicated, deterministically ordered list.
 */
class HandlerDescriptorScannerTest {

    private static final String DESCRIPTOR_ENTRY = "META-INF/kekrop/handler.properties";

    // Pins MAVEN-PLUGIN-DISCOVERY-7
    @Test
    void collectsTheGavFromAJarThatCarriesAValidDescriptor(@TempDir Path dir) throws IOException {
        Path jar = writeJar(dir, "feature.jar", "handler = org.kekrop:kekrop-a-handler:1.0");

        List<HandlerCoordinates> result = HandlerDescriptorScanner.scan(List.of(jar));

        assertThat(result)
                .containsExactly(HandlerCoordinates.parse("org.kekrop:kekrop-a-handler:1.0"));
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-7
    @Test
    void skipsAJarWithoutADescriptorAndReportsNothingForIt(@TempDir Path dir) throws IOException {
        Path plainDep = writeJar(dir, "plain-dep.jar", null);

        List<HandlerCoordinates> result = HandlerDescriptorScanner.scan(List.of(plainDep));

        assertThat(result).isEmpty();
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-7
    @Test
    void anEmptyInputYieldsAnEmptyList() {
        assertThat(HandlerDescriptorScanner.scan(List.of())).isEmpty();
    }

    @Test
    void scanWithJarsKeepsTheFirstJarOnDuplicateCoordinates(@TempDir Path dir) throws IOException {
        Path first = writeJar(dir, "first.jar", "handler = org.kekrop:kekrop-a-handler:1.0");
        Path second = writeJar(dir, "second.jar", "handler = org.kekrop:kekrop-a-handler:1.0");

        Map<HandlerCoordinates, Path> result =
                HandlerDescriptorScanner.scanWithJars(List.of(first, second));

        assertThat(result)
                .containsOnlyKeys(HandlerCoordinates.parse("org.kekrop:kekrop-a-handler:1.0"));
        assertThat(result.get(HandlerCoordinates.parse("org.kekrop:kekrop-a-handler:1.0")))
                .isEqualTo(first);
    }

    @Test
    void scanWithJarsOrdersKeysByGroupArtifactVersionRegardlessOfInputOrder(@TempDir Path dir)
            throws IOException {
        Path z = writeJar(dir, "z.jar", "handler = org.kekrop:z-handler:1.0");
        Path a2 = writeJar(dir, "a2.jar", "handler = org.kekrop:a-handler:2.0");
        Path a1 = writeJar(dir, "a1.jar", "handler = org.kekrop:a-handler:1.0");

        Map<HandlerCoordinates, Path> result =
                HandlerDescriptorScanner.scanWithJars(List.of(z, a2, a1));

        assertThat(result.keySet())
                .containsExactly(
                        HandlerCoordinates.parse("org.kekrop:a-handler:1.0"),
                        HandlerCoordinates.parse("org.kekrop:a-handler:2.0"),
                        HandlerCoordinates.parse("org.kekrop:z-handler:1.0"));
        assertThat(result.values()).containsExactly(a1, a2, z);
    }

    @Test
    void scanWithJarsReturnsAnUnmodifiableMap(@TempDir Path dir) throws IOException {
        Path jar = writeJar(dir, "feature.jar", "handler = org.kekrop:kekrop-a-handler:1.0");

        Map<HandlerCoordinates, Path> result = HandlerDescriptorScanner.scanWithJars(List.of(jar));

        assertThat(result).isUnmodifiable();
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-8
    @Test
    void failsFastWhenTheDescriptorIsMissingTheHandlerKey(@TempDir Path dir) throws IOException {
        Path broken = writeJar(dir, "no-handler-key.jar", "somethingElse = org.kekrop:x:1.0");

        assertThatThrownBy(() -> HandlerDescriptorScanner.scan(List.of(broken)))
                .isInstanceOf(HandlerDescriptorException.class)
                .hasMessageContaining("no-handler-key.jar");
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-8
    @Test
    void failsFastWhenTheGavHasFewerThanThreeSegments(@TempDir Path dir) throws IOException {
        Path broken =
                writeJar(dir, "too-few-segments.jar", "handler = org.kekrop:kekrop-a-handler");

        assertThatThrownBy(() -> HandlerDescriptorScanner.scan(List.of(broken)))
                .isInstanceOf(HandlerDescriptorException.class)
                .hasMessageContaining("too-few-segments.jar");
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-8
    @Test
    void failsFastWhenTheGavHasAnEmptySegment(@TempDir Path dir) throws IOException {
        Path broken = writeJar(dir, "empty-segment.jar", "handler = org.kekrop::1.0");

        assertThatThrownBy(() -> HandlerDescriptorScanner.scan(List.of(broken)))
                .isInstanceOf(HandlerDescriptorException.class)
                .hasMessageContaining("empty-segment.jar");
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-8
    @Test
    void failsFastWhenTheGavHasMoreThanThreeSegments(@TempDir Path dir) throws IOException {
        Path broken = writeJar(dir, "too-many-segments.jar", "handler = a:b:c:d");

        assertThatThrownBy(() -> HandlerDescriptorScanner.scan(List.of(broken)))
                .isInstanceOf(HandlerDescriptorException.class)
                .hasMessageContaining("too-many-segments.jar");
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-8
    @Test
    void failsFastWhenAGavSegmentIsWhitespaceOnly(@TempDir Path dir) throws IOException {
        Path broken = writeJar(dir, "whitespace-segment.jar", "handler = org.kekrop: :1.0");

        assertThatThrownBy(() -> HandlerDescriptorScanner.scan(List.of(broken)))
                .isInstanceOf(HandlerDescriptorException.class)
                .hasMessageContaining("whitespace-segment.jar");
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-8
    @Test
    void failsFastWhenAJarCannotBeReadAsAnArchive(@TempDir Path dir) throws IOException {
        // A plain non-jar file: JarFile fails to open it, exercising the scanner's IOException
        // branch.
        Path corrupt = dir.resolve("not-a-real.jar");
        Files.writeString(corrupt, "this is not a zip archive");

        assertThatThrownBy(() -> HandlerDescriptorScanner.scan(List.of(corrupt)))
                .isInstanceOf(HandlerDescriptorException.class)
                .hasMessageContaining("not-a-real.jar");
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-9
    @Test
    void collapsesTwoJarsReferencingTheSameHandlerGavIntoOneEntry(@TempDir Path dir)
            throws IOException {
        Path first =
                writeJar(dir, "feature-light.jar", "handler = org.kekrop:kekrop-a-handler:1.0");
        Path second =
                writeJar(dir, "feature-again.jar", "handler = org.kekrop:kekrop-a-handler:1.0");

        List<HandlerCoordinates> result = HandlerDescriptorScanner.scan(List.of(first, second));

        assertThat(result)
                .containsExactly(HandlerCoordinates.parse("org.kekrop:kekrop-a-handler:1.0"));
    }

    // Pins MAVEN-PLUGIN-DISCOVERY-9
    @Test
    void ordersDistinctHandlersDeterministicallyRegardlessOfInputOrder(@TempDir Path dir)
            throws IOException {
        Path zJar = writeJar(dir, "z-feature.jar", "handler = org.kekrop:kekrop-z-handler:1.0");
        Path aJar = writeJar(dir, "a-feature.jar", "handler = org.kekrop:kekrop-a-handler:1.0");
        Path mJar = writeJar(dir, "m-feature.jar", "handler = org.kekrop:kekrop-m-handler:1.0");

        List<HandlerCoordinates> result = HandlerDescriptorScanner.scan(List.of(zJar, aJar, mJar));

        assertThat(result)
                .containsExactly(
                        HandlerCoordinates.parse("org.kekrop:kekrop-a-handler:1.0"),
                        HandlerCoordinates.parse("org.kekrop:kekrop-m-handler:1.0"),
                        HandlerCoordinates.parse("org.kekrop:kekrop-z-handler:1.0"));
    }

    /**
     * Fabricates a real jar in {@code dir}. When {@code descriptorContent} is non-null it is written to
     * {@code META-INF/kekrop/handler.properties}; a dummy class entry is always added so the jar is a
     * realistic, non-empty archive.
     */
    private static Path writeJar(Path dir, String jarName, String descriptorContent)
            throws IOException {
        Path jar = dir.resolve(jarName);
        try (OutputStream out = Files.newOutputStream(jar);
                JarOutputStream jos = new JarOutputStream(out)) {
            if (descriptorContent != null) {
                jos.putNextEntry(new JarEntry(DESCRIPTOR_ENTRY));
                jos.write(descriptorContent.getBytes(StandardCharsets.UTF_8));
                jos.closeEntry();
            }
            jos.putNextEntry(new JarEntry("com/example/Dummy.class"));
            jos.write(new byte[] {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
            jos.closeEntry();
        }
        return jar;
    }
}
