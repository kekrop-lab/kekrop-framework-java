package org.kekrop.maven;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Maven-agnostic scanner that discovers build-time handler artifacts from a set of dependency jars.
 * <p>
 * Given the project's resolved dependency jars (as plain {@link Path}s), it reads each jar for the handler
 * descriptor {@code META-INF/kekrop/handler.properties}, extracts the single {@code handler} key
 * ({@code groupId:artifactId:version}), and returns the de-duplicated, deterministically ordered list of
 * handler coordinates.
 * <p>
 * <b>Data-only, no classloading (load-bearing).</b> Each jar is opened as <b>data</b> via
 * {@link JarFile}; no {@code ClassLoader} is ever built and no application class is ever loaded. This is
 * the same invariant that keeps build-time codegen off the application runtime — reading a descriptor
 * must never trigger classloading of the user's (or the handler's) code.
 * <p>
 * <b>Fail-fast.</b> A jar without the descriptor is simply skipped (the normal case for every non-kekrop
 * dependency). But a jar that <em>has</em> the descriptor yet carries a broken contract — the
 * {@code handler} key missing, or a value that is not exactly three non-empty segments — is a build
 * error: it throws {@link HandlerDescriptorException} naming the offending jar, rather than silently
 * dropping the feature.
 * <p>
 * <b>Deterministic order.</b> The result is ordered by (groupId, artifactId, version) so the output is
 * stable regardless of the iteration order of the input artifact set, keeping the oracle and the
 * downstream resolution reproducible.
 */
public final class HandlerDescriptorScanner {

    /** Location of the descriptor inside a feature's <em>light</em> artifact. */
    private static final String DESCRIPTOR_PATH = "META-INF/kekrop/handler.properties";

    /** The single descriptor key carrying the handler's {@code groupId:artifactId:version}. */
    private static final String HANDLER_KEY = "handler";

    private HandlerDescriptorScanner() {
        // Stateless utility; not instantiable.
    }

    /**
     * Scans the given jars for handler descriptors and collects their coordinates.
     *
     * @param jars the dependency jars to scan, as data; never {@code null}
     * @return the de-duplicated coordinates ordered by (groupId, artifactId, version), as an immutable
     *         snapshot; never {@code null}, possibly empty
     * @throws HandlerDescriptorException if any jar carries a present-but-invalid descriptor, or a jar
     *                                    cannot be read as an archive
     */
    @NotNull
    public static List<HandlerCoordinates> scan(@NotNull Collection<Path> jars) {
        return List.copyOf(scanWithJars(jars).keySet());
    }

    /**
     * Like {@link #scan(Collection)}, but also reports which jar carries each descriptor, so a caller can
     * name the offending lib in a diagnostic (MAVEN-PLUGIN-DISCOVERY-17). {@link #scan(Collection)}
     * delegates here, so both share one discovery order.
     *
     * @param jars the dependency jars to scan, as data; never {@code null}. When several jars name the
     *             same coordinates, the first in this collection's iteration order is the one reported.
     * @return an immutable map from the de-duplicated coordinates to the first scanned jar that named
     *         them, iterating in (groupId, artifactId, version) order whatever the order of {@code jars};
     *         never {@code null}, possibly empty. {@code put} and {@code remove} throw
     *         {@link UnsupportedOperationException}.
     * @throws HandlerDescriptorException if any jar carries a present-but-invalid descriptor, or a jar
     *                                    cannot be read as an archive
     */
    @NotNull
    public static Map<HandlerCoordinates, Path> scanWithJars(@NotNull Collection<Path> jars) {
        // First jar wins on dedup; the result is sorted below, so the input iteration order never
        // leaks
        // into the output order.
        Map<HandlerCoordinates, Path> collected = new LinkedHashMap<>();
        for (Path jar : jars) {
            HandlerCoordinates coordinates = readDescriptor(jar);
            if (coordinates != null) {
                collected.putIfAbsent(coordinates, jar);
            }
        }
        List<HandlerCoordinates> ordered = new ArrayList<>(collected.keySet());
        ordered.sort(
                Comparator.comparing(HandlerCoordinates::groupId)
                        .thenComparing(HandlerCoordinates::artifactId)
                        .thenComparing(HandlerCoordinates::version));
        Map<HandlerCoordinates, Path> sorted = new LinkedHashMap<>();
        for (HandlerCoordinates coordinates : ordered) {
            sorted.put(coordinates, collected.get(coordinates));
        }
        // Defensive immutable view (Map.copyOf would lose the order, so wrap instead).
        return Collections.unmodifiableMap(sorted);
    }

    /**
     * Reads the descriptor from a single jar, or returns {@code null} if the jar carries none.
     *
     * @param jar the jar to inspect, never {@code null}
     * @return the parsed coordinates, or {@code null} when the jar has no descriptor
     * @throws HandlerDescriptorException on an invalid descriptor or an unreadable archive (message
     *                                    names the offending jar)
     */
    @Nullable
    private static HandlerCoordinates readDescriptor(@NotNull Path jar) {
        try (JarFile jarFile = new JarFile(jar.toFile())) {
            JarEntry entry = jarFile.getJarEntry(DESCRIPTOR_PATH);
            if (entry == null) {
                // No descriptor: an ordinary non-kekrop dependency. Skip it silently.
                return null;
            }
            Properties properties = new Properties();
            // Read as UTF-8 via load(Reader): Properties.load(InputStream) would decode ISO-8859-1,
            // but the descriptor convention (src/it/handler-descriptor/verify.groovy) reads this
            // same file as UTF-8, so both sides must agree on the charset.
            try (InputStream in = jarFile.getInputStream(entry);
                    Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            String handlerValue = properties.getProperty(HANDLER_KEY);
            if (handlerValue == null) {
                throw new HandlerDescriptorException(
                        "Handler descriptor '"
                                + DESCRIPTOR_PATH
                                + "' in jar '"
                                + jar
                                + "' is missing the required '"
                                + HANDLER_KEY
                                + "' key");
            }
            try {
                return HandlerCoordinates.parse(handlerValue.trim());
            } catch (HandlerDescriptorException e) {
                // Re-throw with the offending jar named, so the build error is diagnosable.
                throw new HandlerDescriptorException(
                        "Handler descriptor '"
                                + DESCRIPTOR_PATH
                                + "' in jar '"
                                + jar
                                + "' has an invalid '"
                                + HANDLER_KEY
                                + "' value: "
                                + e.getMessage(),
                        e);
            }
        } catch (IOException e) {
            throw new HandlerDescriptorException(
                    "Could not read jar '" + jar + "' while scanning for a handler descriptor", e);
        }
    }
}
