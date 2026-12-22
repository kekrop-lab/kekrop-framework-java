package org.kekrop.maven;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.EngineLog;

/**
 * Maven-agnostic seam that does the actual work of the {@code package-app} goal: given the project's own already-built main jar and its resolved runtime-scope dependency
 * closure, writes a runnable copy of the application under an output directory — a thin jar (the
 * project's own classes, manifest rewritten to carry {@code Main-Class}/{@code Class-Path}) plus a
 * {@code lib/} directory holding every runtime dependency, so {@code java -jar <app>.jar}, run from
 * that directory, starts the application.
 * <p>
 * <b>No merged/shaded jar, by design (MAVEN-PLUGIN-PACKAGING-2).</b> Every dependency stays its own file in
 * {@code lib/}.
 * <p>
 * <b>{@code lib/} file naming includes the groupId.</b> {@code artifactId-version} alone lets two artifacts from different groups silently overwrite each other on disk — the identical
 * class of silent loss this feature exists to remove, one directory level down. {@link #packageApp}
 * therefore fails fast (an {@link IllegalStateException}, since ordinary Maven artifact resolution can
 * never produce two distinct resolved artifacts mapping to the same {@code groupId-artifactId-baseVersion
 * [-classifier].extension} name) rather than silently let one copy win.
 * <p>
 * <b>Idempotent re-run (same bar as {@link PristineStore}).</b> This class owns the whole output
 * directory: {@link #packageApp} deletes whatever a previous run left there before writing, so a
 * dependency removed from the consumer's pom does not linger in {@code lib/} and a second run without an
 * intervening {@code clean} produces the tree of the current inputs, none of a previous run's. This is
 * simpler than {@link PristineStore}'s restore/snapshot/prune bookkeeping because nothing here is
 * rewritten in place; every file this goal ever produces is written fresh, every run.
 * <p>
 * <b>The main class must exist (MAVEN-PLUGIN-PACKAGING-3).</b> {@link #packageApp} reads the jar entry
 * names of the main artifact and of every library and refuses when none holds the class file of
 * {@code mainClass}: a jar whose {@code Main-Class} names nothing would only fail later, at
 * {@code java -jar}. The check runs before the output directory is cleaned, so a refused run leaves an
 * earlier run's tree intact. It looks for existence only: no class is loaded and no {@code main}
 * method is searched for.
 * <p>
 * <b>The project's own main artifact is never modified.</b> This class only ever READS {@code
 * mainArtifactFile} (via {@link JarFile}) and writes a separate copy under {@code outputDirectory} — the
 * artifact {@code install}/{@code deploy} publish is untouched, and nothing is attached to the project.
 * <p>
 * <b>Class-Path line wrapping is {@link Manifest}'s own job, never hand-wrapped.</b>
 * {@link #writeAppJar} builds one logical {@code Class-Path} string and hands it to a
 * real {@link Manifest}, which folds it into 72-byte continuation lines on write and un-folds it
 * transparently on read — this class never slices the string itself.
 * <p>
 * <b>Containment guard on {@code outputDirectory}.</b> Since {@code outputDirectory} is a plain, user-configurable {@code @Parameter} with no {@code readonly}
 * restriction (unlike {@link PristineStore}'s own pristine tree, always derived from {@code
 * buildDirectory}), and {@link #packageApp} recursively deletes it unconditionally, {@link #packageApp}
 * refuses outright when {@code outputDirectory} resolves to {@code projectBaseDirectory} itself or to any
 * ancestor of it — wiping either would destroy the project's own sources. Any other location (inside
 * {@code target/}, or a sibling directory entirely outside the project) is unaffected, matching {@code
 * maven-clean-plugin}'s own posture toward its {@code directory} parameter.
 */
public final class KekropAppPackager {

    private static final String LIB_DIRECTORY_NAME = "lib";

    private KekropAppPackager() {
        // Stateless utility; not instantiable.
    }

    /**
     * One resolved runtime dependency to copy under {@code lib/} — the Maven-agnostic shape {@link
     * KekropPackageAppMojo} maps a project's resolved {@code Artifact}s into, so this class stays
     * unit-testable with no {@code MavenProject} at all (mirroring {@code HandlerCoordinates}).
     *
     * @param file        the resolved artifact file to copy, never {@code null}
     * @param groupId     the artifact's groupId, never {@code null} or blank
     * @param artifactId  the artifact's artifactId, never {@code null} or blank
     * @param baseVersion the artifact's base version (SNAPSHOT-stable, never a timestamped/build-numbered
     *                    resolved version), never {@code null} or blank
     * @param classifier  the artifact's classifier, or {@code null}/blank when it has none
     * @param extension   the file extension this artifact's {@code ArtifactHandler} declares (e.g.
     *                    {@code "jar"}), never {@code null} or blank
     */
    public record LibraryArtifact(
            @NotNull Path file,
            @NotNull String groupId,
            @NotNull String artifactId,
            @NotNull String baseVersion,
            @Nullable String classifier,
            @NotNull String extension) {}

    /**
     * Writes the runnable copy of the application under {@code outputDirectory}: clears whatever a
     * previous run left there, copies every entry of {@code libraries} under {@code lib/} (named
     * {@code groupId-artifactId-baseVersion[-classifier].extension}), and writes
     * {@code <finalName>.jar} — a copy of {@code mainArtifactFile} whose manifest carries
     * {@code Main-Class: mainClass} and a {@code Class-Path} naming every {@code lib/} entry (as a
     * percent-encoded relative URL), every other original manifest attribute kept.
     *
     * @param mainArtifactFile     the project's own already-built main jar (read-only; never modified),
     *                             never {@code null}
     * @param mainClass            the application's entry point, never {@code null} or blank; surrounding
     *                             whitespace is ignored and a slash-separated name is read as dotted for
     *                             the existence check, as the JVM launcher does
     * @param finalName            the packaged jar's file name, without the {@code .jar} extension, never
     *                             {@code null} or blank
     * @param outputDirectory      the directory this goal owns and writes under (ordinarily
     *                             {@code target/app}), never {@code null}
     * @param projectBaseDirectory the project's own base directory, never {@code null} — the containment
     *                             guard's reference point (class Javadoc)
     * @param libraries            every resolved runtime dependency to copy under {@code lib/}, never
     *                             {@code null}; possibly empty
     * @param log                  the build log to report the outcome through, never {@code null}
     * @throws IOException              on any failure clearing the output directory, copying a library, or
     *                                   reading/writing a jar
     * @throws IllegalArgumentException if {@code outputDirectory} resolves to {@code projectBaseDirectory}
     *                                   itself or to any ancestor of it (class Javadoc)
     * @throws IllegalArgumentException if the class file of {@code mainClass} is found neither in
     *                                   {@code mainArtifactFile} nor in any of {@code libraries}; thrown
     *                                   before the output directory is touched
     * @throws IllegalStateException    if two distinct libraries would map to the identical {@code lib/}
     *                                   file name — unreachable under ordinary Maven artifact resolution,
     *                                   see the class Javadoc
     */
    public static void packageApp(
            @NotNull Path mainArtifactFile,
            @NotNull String mainClass,
            @NotNull String finalName,
            @NotNull Path outputDirectory,
            @NotNull Path projectBaseDirectory,
            @NotNull List<LibraryArtifact> libraries,
            @NotNull EngineLog log)
            throws IOException {
        requireOutputDirectoryOutsideBasedir(outputDirectory, projectBaseDirectory);
        // Before the output directory is cleaned: a missing main class must leave an earlier run's
        // tree untouched (MAVEN-PLUGIN-PACKAGING-3, MAVEN-PLUGIN-PACKAGER-1).
        requireMainClassPresent(mainArtifactFile, mainClass, libraries);
        deleteRecursively(outputDirectory);
        Path libDirectory = outputDirectory.resolve(LIB_DIRECTORY_NAME);
        Files.createDirectories(libDirectory);

        // Deterministic order: derive every library's own target file name up front, so a naming
        // collision (see the class Javadoc) is caught before anything is copied, and so the
        // Class-Path
        // below is built from the SAME sorted name list the files were actually written under.
        Map<String, LibraryArtifact> librariesByFileName = new LinkedHashMap<>();
        for (LibraryArtifact library : libraries) {
            String fileName = libraryFileName(library);
            LibraryArtifact previous = librariesByFileName.putIfAbsent(fileName, library);
            if (previous != null) {
                throw new IllegalStateException(
                        "Two resolved runtime dependencies map to the same '"
                                + LIB_DIRECTORY_NAME
                                + "/"
                                + fileName
                                + "' file name: '"
                                + previous.file()
                                + "' and '"
                                + library.file()
                                + "' - this should be unreachable under ordinary Maven artifact "
                                + "resolution.");
            }
        }
        List<String> sortedFileNames = librariesByFileName.keySet().stream().sorted().toList();
        for (String fileName : sortedFileNames) {
            Files.copy(
                    librariesByFileName.get(fileName).file(),
                    libDirectory.resolve(fileName),
                    StandardCopyOption.REPLACE_EXISTING);
        }

        String classPath =
                sortedFileNames.stream()
                        .map(fileName -> encodeClassPathEntry(LIB_DIRECTORY_NAME + "/" + fileName))
                        .collect(Collectors.joining(" "));

        Path appJar = outputDirectory.resolve(finalName + ".jar");
        writeAppJar(mainArtifactFile, mainClass, classPath, appJar);

        log.info(
                "Kekrop: packaged '"
                        + appJar
                        + "' with "
                        + sortedFileNames.size()
                        + " runtime dependenc"
                        + (sortedFileNames.size() == 1 ? "y" : "ies")
                        + " under '"
                        + libDirectory
                        + "'.");
    }

    /**
     * Derives a library's {@code lib/} file name:
     * {@code groupId-artifactId-baseVersion[-classifier].extension} — package-private so the naming rule itself is directly unit-testable, no
     * {@code packageApp} round-trip needed.
     */
    @NotNull
    static String libraryFileName(@NotNull LibraryArtifact library) {
        StringBuilder name = new StringBuilder();
        name.append(library.groupId())
                .append('-')
                .append(library.artifactId())
                .append('-')
                .append(library.baseVersion());
        if (library.classifier() != null && !library.classifier().isBlank()) {
            name.append('-').append(library.classifier());
        }
        name.append('.').append(library.extension());
        return name.toString();
    }

    /**
     * Percent-encodes {@code relativePath} for use as a manifest {@code Class-Path} entry (at minimum,
     * a space becomes {@code %20}) — package-private so the encoding itself is directly unit-testable.
     * The {@code '/'} path separators stay literal; only the individual path segment's own unsafe
     * characters are encoded.
     */
    @NotNull
    static String encodeClassPathEntry(@NotNull String relativePath) {
        try {
            // scheme = null, host = null: a relative reference whose PATH component gets its unsafe
            // characters percent-encoded on toASCIIString(), while '/' separators inside the path
            // stay
            // literal - exactly the relative-URL shape the jar spec's Class-Path entries require.
            return new URI(null, null, relativePath, null).toASCIIString();
        } catch (URISyntaxException e) {
            throw new IllegalStateException(
                    "Kekrop could not encode Class-Path entry '"
                            + relativePath
                            + "' as a relative URL",
                    e);
        }
    }

    /**
     * Writes {@code targetJar} as a copy of {@code sourceJar}'s entries, with its manifest replaced by a
     * copy of the original one carrying the given {@code Main-Class}/{@code Class-Path} (every other
     * original attribute/section kept).
     */
    private static void writeAppJar(
            @NotNull Path sourceJar,
            @NotNull String mainClass,
            @NotNull String classPath,
            @NotNull Path targetJar)
            throws IOException {
        try (JarFile source = new JarFile(sourceJar.toFile())) {
            Manifest originalManifest = source.getManifest();
            // A copy, never the live object - this class never touches sourceJar's own manifest,
            // only
            // reads it once to seed the rewritten copy written to targetJar.
            Manifest manifest =
                    originalManifest != null ? new Manifest(originalManifest) : new Manifest();
            Attributes mainAttributes = manifest.getMainAttributes();
            if (mainAttributes.getValue(Attributes.Name.MANIFEST_VERSION) == null) {
                mainAttributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
            }
            mainAttributes.put(Attributes.Name.MAIN_CLASS, mainClass);
            if (classPath.isEmpty()) {
                // No runtime dependency at all: never advertise an empty Class-Path attribute, and
                // never
                // keep one the original manifest may have carried - this app jar's own Class-Path
                // is
                // always exactly what this run computed, never inherited.
                mainAttributes.remove(Attributes.Name.CLASS_PATH);
            } else {
                mainAttributes.put(Attributes.Name.CLASS_PATH, classPath);
            }

            Path parent = targetJar.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (OutputStream fileOut = Files.newOutputStream(targetJar);
                    JarOutputStream out = new JarOutputStream(fileOut, manifest)) {
                Enumeration<JarEntry> entries = source.entries();
                byte[] buffer = new byte[8192];
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (JarFile.MANIFEST_NAME.equals(entry.getName())) {
                        // Already written by the JarOutputStream(OutputStream, Manifest)
                        // constructor above,
                        // carrying the rewritten Main-Class/Class-Path - copying the original a
                        // second time
                        // would be a duplicate-entry write.
                        continue;
                    }
                    JarEntry copy = new JarEntry(entry.getName());
                    copy.setTime(entry.getTime());
                    out.putNextEntry(copy);
                    if (!entry.isDirectory()) {
                        try (InputStream in = source.getInputStream(entry)) {
                            int read;
                            while ((read = in.read(buffer)) != -1) {
                                out.write(buffer, 0, read);
                            }
                        }
                    }
                    out.closeEntry();
                }
            }
        }
    }

    /**
     * Refuses when the class file of {@code mainClass} is in neither the main artifact nor a library.
     * Reads jar entry names only, never loads a class and never looks for a {@code main} method. A
     * multi-release jar's {@code META-INF/versions/<n>/} copy counts as present.
     *
     * @param mainArtifactFile the project's main jar, never {@code null}
     * @param mainClass        the configured entry point, never {@code null}
     * @param libraries        the libraries to search after the main artifact, never {@code null}
     * @throws IllegalArgumentException if no jar holds the class; the message names the class file looked
     *                                  for and, when the main artifact has a class of the same simple
     *                                  name, that class as the likely cause (a wrong or missing
     *                                  {@code package} line)
     * @throws IOException              if the main artifact cannot be read as a jar; an unreadable
     *                                  library is skipped, it holds no class
     */
    private static void requireMainClassPresent(
            @NotNull Path mainArtifactFile,
            @NotNull String mainClass,
            @NotNull List<LibraryArtifact> libraries)
            throws IOException {
        // The JVM launcher trims the manifest value and accepts a slash-separated name, so a run
        // that works today must not fail here.
        mainClass = mainClass.strip().replace('/', '.');
        String classFile = mainClass.replace('.', '/') + ".class";
        if (containsEntry(mainArtifactFile, classFile)) {
            return;
        }
        for (LibraryArtifact library : libraries) {
            // No extension filter: the JVM opens every Class-Path entry as a jar by content.
            try {
                if (containsEntry(library.file(), classFile)) {
                    return;
                }
            } catch (IOException e) {
                // Not a readable zip (a directory, a non-jar file): it holds no class, and a build
                // that packaged it fine before must not stop here.
            }
        }
        String simpleName = mainClass.substring(mainClass.lastIndexOf('.') + 1);
        String sameSimpleName = findSameSimpleName(mainArtifactFile, simpleName + ".class");
        StringBuilder message =
                new StringBuilder("Kekrop's 'package-app' goal found no class '")
                        .append(mainClass)
                        .append("' (configured 'mainClass') - looked for '")
                        .append(classFile)
                        .append("' in the project's main artifact '")
                        .append(mainArtifactFile)
                        .append("' and in ")
                        .append(libraries.size())
                        .append(" packaged librar")
                        .append(libraries.size() == 1 ? "y" : "ies")
                        .append('.');
        if (sameSimpleName != null) {
            message.append(" The main artifact does hold the class '")
                    .append(sameSimpleName)
                    .append(
                            "' with the same simple name; the likely cause is a missing or different 'package' ")
                    .append("line in the source, or a 'mainClass' with the wrong package.");
        }
        message.append(" Set 'mainClass' to the fully qualified name of an existing class.");
        throw new IllegalArgumentException(message.toString());
    }

    private static boolean containsEntry(@NotNull Path jar, @NotNull String classFile)
            throws IOException {
        try (JarFile jarFile = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.equals(classFile) || isVersionedCopy(name, classFile)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether {@code name} is {@code META-INF/versions/<digits>/<classFile>} (multi-release jar). */
    private static boolean isVersionedCopy(@NotNull String name, @NotNull String classFile) {
        String prefix = "META-INF/versions/";
        if (!name.startsWith(prefix) || !name.endsWith("/" + classFile)) {
            return false;
        }
        String version = name.substring(prefix.length(), name.length() - classFile.length() - 1);
        return !version.isEmpty() && version.chars().allMatch(Character::isDigit);
    }

    /** The binary name of the first main-artifact class whose file is {@code simpleFile}, or {@code null}. */
    @Nullable
    private static String findSameSimpleName(@NotNull Path jar, @NotNull String simpleFile)
            throws IOException {
        try (JarFile jarFile = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.startsWith("META-INF/")) {
                    continue;
                }
                if (name.equals(simpleFile) || name.endsWith("/" + simpleFile)) {
                    return name.substring(0, name.length() - ".class".length()).replace('/', '.');
                }
            }
        }
        return null;
    }

    /**
     * Refuses when {@code outputDirectory} would, once recursively deleted, take {@code
     * projectBaseDirectory} down with it — i.e. {@code outputDirectory} equals {@code
     * projectBaseDirectory} or is one of its ancestors (class Javadoc's containment guard).
     * Both paths are absolutized and normalized first, so a relative or {@code ..}-carrying {@code
     * outputDirectory} cannot slip past a purely textual comparison.
     */
    private static void requireOutputDirectoryOutsideBasedir(
            @NotNull Path outputDirectory, @NotNull Path projectBaseDirectory) {
        Path normalizedOutput = outputDirectory.toAbsolutePath().normalize();
        Path normalizedBasedir = projectBaseDirectory.toAbsolutePath().normalize();
        if (normalizedBasedir.startsWith(normalizedOutput)) {
            throw new IllegalArgumentException(
                    "Kekrop's 'package-app' goal refuses to use '"
                            + outputDirectory
                            + "' as 'outputDirectory': it resolves to the project base directory ('"
                            + projectBaseDirectory
                            + "') itself or to one of its ancestors, and this goal recursively deletes "
                            + "'outputDirectory' before writing - wiping it would destroy the project's own sources. "
                            + "Point 'outputDirectory' inside 'target/' (the default) or elsewhere outside the project.");
        }
    }

    /** Recursively deletes {@code directory}, if it exists; a no-op when it does not (the first run). */
    private static void deleteRecursively(@NotNull Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(directory)) {
            // Children before parents, so a directory is only deleted once it is empty.
            List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
            for (Path path : paths) {
                Files.delete(path);
            }
        }
    }
}
