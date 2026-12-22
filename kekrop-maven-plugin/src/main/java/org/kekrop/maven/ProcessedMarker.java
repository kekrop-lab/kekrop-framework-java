package org.kekrop.maven;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.FileReplacement;

/**
 * The resource a generation pass leaves in the output it processed, so that a module depending on it
 * does not report its annotated classes as never processed (MAVEN-PLUGIN-UNPROCESSED-1).
 */
final class ProcessedMarker {

    static final String PATH = "META-INF/kekrop/processed.properties";

    // Constant on purpose: a timestamp or a path would change the bytes of a rerun without 'clean'.
    private static final String CONTENT = "processed=true\n";

    private ProcessedMarker() {
        // Stateless utility; not instantiable.
    }

    /**
     * Writes the marker under {@code outputDirectory}, creating missing directories and overwriting an
     * existing marker. Every call leaves the same bytes.
     *
     * @param outputDirectory the compiled-output folder of a completed pass, never {@code null}
     * @throws IOException if the directories or the file cannot be written
     */
    static void write(@NotNull Path outputDirectory) throws IOException {
        Path marker = outputDirectory.resolve(PATH);
        new FileReplacement(outputDirectory.resolveSibling("kekrop"))
                .replace(marker, CONTENT.getBytes(StandardCharsets.UTF_8));
    }
}
