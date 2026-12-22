package org.kekrop.maven;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.net.URLClassLoader;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.plugin.MojoExecutionException;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.AnnotationScanner;
import org.kekrop.engine.EngineLog;
import org.kekrop.engine.UnhandledTriggerDiagnostic;

/**
 * Fails the build when an element of the compile classpath holds classes with Kekrop trigger
 * annotations but no {@link ProcessedMarker}: the plugin never ran over it, so those classes are
 * broken at run time and nothing else would say so (MAVEN-PLUGIN-UNPROCESSED-3).
 * <p>
 * The scan is best-effort on what it cannot read, since most of a classpath is third-party jars
 * (MAVEN-PLUGIN-UNPROCESSED-7).
 */
final class UnprocessedDependencyCheck {

    private static final String PREFIX = "Kekrop found annotated classes that were never processed";

    private static final String CLASS_SUFFIX = ".class";

    @NotNull private final AnnotationScanner scanner = new AnnotationScanner(Set.of());

    @NotNull private final UnhandledTriggerDiagnostic triggers;

    private UnprocessedDependencyCheck(@NotNull UnhandledTriggerDiagnostic triggers) {
        this.triggers = triggers;
    }

    /**
     * Checks every element of the compile classpath except the module's own output directory. Only reads:
     * nothing is written, logged or classloaded from the elements. An element that does not exist is
     * passed over.
     *
     * @param classpathElements the module's resolved compile classpath, never {@code null}
     * @param ownOutput         the module's compiled output directory, never {@code null}
     * @param artifacts         the project's resolved artifacts, which name the elements, never
     *                          {@code null}
     * @param log               the engine log, never {@code null}
     * @throws MojoExecutionException if any element is unmarked and holds a triggered class; the one
     *                                message names all of them
     * @throws IOException            if a classpath element cannot be turned into a URL or the class
     *                                loader over the classpath cannot be closed; what cannot be read in an
     *                                element is skipped, never an error
     */
    static void run(
            @NotNull List<String> classpathElements,
            @NotNull Path ownOutput,
            @NotNull Collection<Artifact> artifacts,
            @NotNull EngineLog log)
            throws MojoExecutionException, IOException {
        Path own = normalize(ownOutput);
        Map<Path, String> coordinates = new HashMap<>();
        for (Artifact artifact : artifacts) {
            if (artifact.getFile() != null) {
                coordinates.put(
                        normalize(artifact.getFile().toPath()),
                        artifact.getGroupId()
                                + ":"
                                + artifact.getArtifactId()
                                + ":"
                                + artifact.getBaseVersion());
            }
        }
        List<String> findings = new ArrayList<>();
        // The platform loader as parent: annotation types come from the project's classpath only,
        // never from the plugin's own realm.
        try (URLClassLoader loader =
                new URLClassLoader(
                        KekropGenerationPipeline.toUrls(classpathElements),
                        ClassLoader.getPlatformClassLoader())) {
            UnprocessedDependencyCheck check =
                    new UnprocessedDependencyCheck(
                            new UnhandledTriggerDiagnostic(Set.of(), loader, log));
            for (String element : classpathElements) {
                Path path = normalize(Path.of(element));
                if (!path.equals(own)) {
                    check.scan(path)
                            .ifPresent(found ->
                                    findings.add(
                                            coordinates.getOrDefault(path, element)
                                                    + " ("
                                                    + found
                                                    + ")"));
                }
            }
        }
        if (!findings.isEmpty()) {
            throw new MojoExecutionException(
                    PREFIX
                            + " in these dependencies: "
                            + String.join(", ", findings)
                            + ". Run the 'generate' goal of kekrop-maven-plugin in each of those "
                            + "modules, or rebuild the artifact with it.");
        }
    }

    @NotNull
    private static Path normalize(@NotNull Path path) {
        return path.toAbsolutePath().normalize();
    }

    /** The first triggered class of an unmarked element, described for the failure message. */
    @NotNull
    private Optional<String> scan(@NotNull Path element) {
        if (Files.isDirectory(element)) {
            return scanDirectory(element);
        }
        return Files.isRegularFile(element) ? scanJar(element) : Optional.empty();
    }

    @NotNull
    private Optional<String> scanDirectory(@NotNull Path directory) {
        if (Files.exists(directory.resolve(ProcessedMarker.PATH))) {
            return Optional.empty();
        }
        for (Path classFile : readableClassFiles(directory)) {
            byte[] classBytes;
            try {
                classBytes = Files.readAllBytes(classFile);
            } catch (IOException e) {
                continue;
            }
            Optional<String> found =
                    inspect(
                            directory.relativize(classFile).toString().replace('\\', '/'),
                            classBytes);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    /** The class files under a directory, sorted; what the walk cannot read is left out. */
    @NotNull
    private static List<Path> readableClassFiles(@NotNull Path directory) {
        List<Path> classFiles = new ArrayList<>();
        try {
            Files.walkFileTree(
                    directory,
                    new SimpleFileVisitor<>() {
                        @Override
                        public @NotNull FileVisitResult visitFile(
                                @NotNull Path file, @NotNull BasicFileAttributes attributes) {
                            if (attributes.isRegularFile()
                                    && file.toString().endsWith(CLASS_SUFFIX)) {
                                classFiles.add(file);
                            }
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public @NotNull FileVisitResult visitFileFailed(
                                @NotNull Path file, @NotNull IOException failure) {
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public @NotNull FileVisitResult postVisitDirectory(
                                @NotNull Path visited, IOException failure) {
                            return FileVisitResult.CONTINUE;
                        }
                    });
        } catch (IOException e) {
            // The visitor swallows every failure; what was collected before one still counts.
        }
        Collections.sort(classFiles);
        return classFiles;
    }

    @NotNull
    private Optional<String> scanJar(@NotNull Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            if (zip.getEntry(ProcessedMarker.PATH) != null) {
                return Optional.empty();
            }
            Iterator<? extends ZipEntry> entries = zip.entries().asIterator();
            while (entries.hasNext()) {
                ZipEntry entry = entries.next();
                if (entry.getName().endsWith(CLASS_SUFFIX)) {
                    Optional<String> found = inspectEntry(zip, entry);
                    if (found.isPresent()) {
                        return found;
                    }
                }
            }
            return Optional.empty();
        } catch (IOException e) {
            // Not a readable jar: it counts as carrying no trigger and nothing is said about it.
            return Optional.empty();
        }
    }

    @NotNull
    private Optional<String> inspectEntry(@NotNull ZipFile zip, @NotNull ZipEntry entry) {
        try (InputStream in = zip.getInputStream(entry)) {
            return inspect(entry.getName(), in.readAllBytes());
        } catch (IOException e) {
            // This entry only: the rest of the jar is still scanned.
            return Optional.empty();
        }
    }

    @NotNull
    private Optional<String> inspect(@NotNull String resource, byte[] classBytes) {
        try {
            if (!namesTrigger(classBytes)) {
                return Optional.empty();
            }
            String className =
                    resource.substring(0, resource.length() - CLASS_SUFFIX.length())
                            .replace('/', '.');
            return scanner.annotationNames(classBytes).stream()
                    .map(triggers::triggerNamedBy)
                    .flatMap(Optional::stream)
                    .findFirst()
                    .map(annotation -> className + " is annotated @" + annotation);
        } catch (RuntimeException e) {
            // Malformed or unsupported for the Class-File API: no trigger (BytecodeException and
            // the JDK's own unchecked rejections alike).
            return Optional.empty();
        }
    }

    /**
     * The cheap pre-filter (MAVEN-PLUGIN-UNPROCESSED-8): reads the constant pool only. A class can
     * carry a trigger annotation only if the pool holds an annotation attribute name and the
     * descriptor of a trigger type.
     */
    private boolean namesTrigger(byte[] classBytes) {
        boolean annotated = false;
        List<String> descriptors = new ArrayList<>();
        for (PoolEntry entry : ClassFile.of().parse(classBytes).constantPool()) {
            if (entry instanceof Utf8Entry utf8) {
                String value = utf8.stringValue();
                if (value.startsWith("Runtime") && value.endsWith("Annotations")) {
                    annotated = true;
                } else if (isClassDescriptor(value)) {
                    descriptors.add(value);
                }
            }
        }
        return annotated
                && descriptors.stream()
                        .map(value -> value.substring(1, value.length() - 1).replace('/', '.'))
                        .anyMatch(triggers::isTrigger);
    }

    // A string constant may merely look like a descriptor; the characters no class name holds rule
    // most of those out before a resource lookup.
    private static boolean isClassDescriptor(@NotNull String value) {
        int end = value.length() - 1;
        if (end < 2 || value.charAt(0) != 'L' || value.indexOf(';') != end) {
            return false;
        }
        return value.chars().noneMatch(c -> c == '<' || c == '.' || c == '[' || c == ' ');
    }
}
