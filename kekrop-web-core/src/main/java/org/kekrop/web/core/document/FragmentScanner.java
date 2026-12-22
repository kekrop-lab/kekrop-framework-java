package org.kekrop.web.core.document;

import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;

/**
 * Enumerates every fragment on a {@link ClassLoader}'s own classpath under a given resource prefix —
 * the runtime half of the assembly ({@code WEB-CORE-DOCUMENT-8}), kept separate
 * from {@link FragmentMerger} so the merge algorithm itself is testable against hand-written fragments
 * with no classpath/classloader involved at all.
 *
 * <p>Handles the two classpath-entry shapes a real deployment actually produces: an exploded classes
 * directory ({@code file:} — this project's own Maven reactor and every test rig) and a packaged jar
 * ({@code jar:} — read via {@link JarFile}, matching by entry-NAME prefix rather than assuming a
 * literal directory entry exists for the scanned prefix itself, since not every jar writer adds one). A
 * classpath root under a third protocol is a fail-fast {@link ApiDocumentMergeException}, never a
 * silently-skipped root.
 */
final class FragmentScanner {

    private FragmentScanner() {}

    /**
     * Reads every {@code .json} fragment under {@code resourcePrefix} from every classpath root of
     * {@code classLoader} that has the prefix, as a directory or a jar.
     *
     * @param classLoader    the classloader whose classpath is scanned, never {@code null}
     * @param resourcePrefix the resource path prefix to scan under (e.g. {@code
     *                       "META-INF/kekrop/openapi/"}), never {@code null}
     * @return every fragment found, sorted by {@link Fragment#name()} for a deterministic merge input —
     *         never {@code null}, possibly empty
     * @throws NullPointerException      if {@code classLoader} or {@code resourcePrefix} is {@code null}
     * @throws ApiDocumentMergeException if the classpath cannot be enumerated or a root cannot be read, or
     *                                   a root uses a protocol other than {@code file} and {@code jar}
     */
    @NotNull
    static List<Fragment> scan(@NotNull ClassLoader classLoader, @NotNull String resourcePrefix) {
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(resourcePrefix, "resourcePrefix");
        String normalizedPrefix =
                resourcePrefix.endsWith("/") ? resourcePrefix : resourcePrefix + "/";
        String directoryResource = normalizedPrefix.substring(0, normalizedPrefix.length() - 1);

        List<Fragment> fragments = new ArrayList<>();
        Enumeration<URL> roots;
        try {
            roots = classLoader.getResources(directoryResource);
        } catch (IOException e) {
            throw new ApiDocumentMergeException(
                    "failed to enumerate the classpath for '" + directoryResource + "'.", e);
        }
        while (roots.hasMoreElements()) {
            URL root = roots.nextElement();
            switch (root.getProtocol()) {
                case "file" -> scanDirectory(root, normalizedPrefix, fragments);
                case "jar" -> scanJar(root, normalizedPrefix, fragments);
                default ->
                        throw new ApiDocumentMergeException(
                                "unsupported classpath protocol '"
                                        + root.getProtocol()
                                        + "' for resource root "
                                        + root
                                        + " -- only 'file' and 'jar' are recognized.");
            }
        }
        fragments.sort(Comparator.comparing(Fragment::name));
        return fragments;
    }

    private static void scanDirectory(
            @NotNull URL root,
            @NotNull String normalizedPrefix,
            @NotNull List<Fragment> fragments) {
        Path dir;
        try {
            dir = Path.of(root.toURI());
        } catch (URISyntaxException e) {
            throw new ApiDocumentMergeException(
                    "malformed classpath directory URL " + root + ".", e);
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path path :
                    paths.filter(Files::isRegularFile)
                            .filter(p -> p.toString().endsWith(".json"))
                            .toList()) {
                String relative = dir.relativize(path).toString().replace('\\', '/');
                String name = normalizedPrefix + relative;
                try {
                    fragments.add(new Fragment(name, Files.readAllBytes(path)));
                } catch (IOException e) {
                    throw new ApiDocumentMergeException(
                            "failed to read fragment '" + name + "'.", e);
                }
            }
        } catch (IOException e) {
            throw new ApiDocumentMergeException(
                    "failed to walk classpath directory " + dir + ".", e);
        }
    }

    /**
     * Opens {@code root}'s own underlying jar file directly (never through {@link
     * JarURLConnection#getJarFile()}'s shared, cached connection) so this method can close it
     * deterministically in a try-with-resources block the instant this scan finishes, rather than
     * leaving a cached {@link JarFile} open for the JVM's own lifetime.
     */
    private static void scanJar(
            @NotNull URL root,
            @NotNull String normalizedPrefix,
            @NotNull List<Fragment> fragments) {
        Path jarPath;
        try {
            JarURLConnection connection = (JarURLConnection) root.openConnection();
            jarPath = Path.of(connection.getJarFileURL().toURI());
        } catch (IOException | URISyntaxException e) {
            throw new ApiDocumentMergeException(
                    "failed to resolve the jar file backing classpath root " + root + ".", e);
        }
        try (JarFile jarFile = new JarFile(jarPath.toFile())) {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()
                        || !name.startsWith(normalizedPrefix)
                        || !name.endsWith(".json")) {
                    continue;
                }
                try (InputStream in = jarFile.getInputStream(entry)) {
                    fragments.add(new Fragment(name, in.readAllBytes()));
                }
            }
        } catch (IOException e) {
            throw new ApiDocumentMergeException("failed to read jar " + jarPath + ".", e);
        }
    }
}
