package org.kekrop.maven;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.EngineLog;
import org.kekrop.lifecycle.KekropConfigKeyDescriptor;

/**
 * Maven-agnostic seam that formats a set of {@code kekrop-lifecycle}
 * {@link KekropConfigKeyDescriptor} records into {@code target/kekrop.properties.example} — every key
 * commented out, grouped by module, with its type, description and environment-variable name, so an
 * application developer can see and copy-paste what every module on the application's classpath accepts
 * without ever reading that module's own source.
 * <p>
 * <b>Reader vs. writer split, mirroring {@link RegistrarServiceFileWriter}.</b> {@code KekropMojo}'s
 * sibling {@code KekropConfigExampleMojo} owns the Maven-specific half (resolving the application's
 * <em>runtime-scope</em> classpath, per {@code KekropConfigDescriptorReader.load}); this class is the
 * Maven-agnostic formatting/writing half, kept separate for the same reason
 * {@code HandlerDescriptorScanner}/{@code RegistrarServiceFileWriter} are: it is unit-testable directly
 * over hand-built {@link KekropConfigKeyDescriptor} records, no {@code MavenProject}, no classpath, no
 * real Maven build needed.
 * <p>
 * <b>The environment-variable name is derived here, never stored (following
 * {@link KekropConfigKeyDescriptor}'s own Javadoc decision).</b> {@code KekropConfigSource} already maps
 * a {@code prefix.key} to its environment-variable name mechanically (every {@code .}/{@code -} replaced
 * with {@code _}, upper-cased) but that mapping method is package-private to {@code org.kekrop.lifecycle}
 * — exactly as that Javadoc anticipates ("any reader computes it from key() the same way
 * {@code KekropConfigSource} does"), this writer re-derives the identical mapping itself rather than
 * storing a second, independently-authored copy that could drift from it.
 * <p>
 * <b>Secret values are never written, not even as a placeholder (MAVEN-PLUGIN-CONFIG-6).</b> A key
 * flagged {@link KekropConfigKeyDescriptor#secret()} gets an empty commented assignment
 * ({@code #database.password=}).
 * <p>
 * <b>Deterministic, byte-identical output.</b> Entries are sorted by their full {@code prefix.key} (which
 * already groups them by module prefix, since a key always contains a literal {@code .} separating the
 * two — module names never collide across that boundary), the file is written with a fixed {@code \n}
 * line separator regardless of platform, and nothing timestamp- or iteration-order-dependent is emitted:
 * the same descriptor set always produces the same bytes.
 * <p>
 * <b>No descriptors, no file.</b> An application whose classpath declares no
 * {@code kekrop-lifecycle} config descriptor at all gets no {@code kekrop.properties.example} — not an
 * empty or near-empty one — and a stale file a previous run may have left (the classpath legitimately
 * lost its last descriptor between runs) is removed rather than left behind to mislead.
 */
public final class KekropConfigExampleWriter {

    /** The file name this writer produces, under the project's build directory ({@code target/}). */
    public static final String OUTPUT_FILE_NAME = "kekrop.properties.example";

    private KekropConfigExampleWriter() {
        // Stateless utility; not instantiable.
    }

    /**
     * Formats {@code descriptors} and writes them to {@code targetFile}, or removes {@code targetFile}
     * (and logs one info line) when {@code descriptors} is empty.
     *
     * @param descriptors every declared config key to include, never {@code null}; an empty list writes
     *                    nothing (see the class Javadoc's "No descriptors, no file")
     * @param targetFile  the file to write (or remove), never {@code null} - its parent directory is
     *                    created if it does not already exist
     * @param log         the build log to report the outcome through, never {@code null}
     * @throws IOException if creating the parent directory, deleting a stale file, or writing the new
     *                      one fails
     * @throws NullPointerException if any argument is {@code null}
     */
    public static void write(
            @NotNull List<KekropConfigKeyDescriptor> descriptors,
            @NotNull Path targetFile,
            @NotNull EngineLog log)
            throws IOException {
        Objects.requireNonNull(descriptors, "descriptors");
        Objects.requireNonNull(targetFile, "targetFile");
        Objects.requireNonNull(log, "log");

        if (descriptors.isEmpty()) {
            if (Files.deleteIfExists(targetFile)) {
                log.info(
                        "Kekrop: no config-key descriptors found on the application's runtime classpath - "
                                + "removed the stale '"
                                + targetFile
                                + "' left by an earlier run.");
            } else {
                log.info(
                        "Kekrop: no config-key descriptors found on the application's runtime classpath - "
                                + "not writing '"
                                + targetFile
                                + "'.");
            }
            return;
        }

        String content = format(descriptors);
        Path parent = targetFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(targetFile, content, StandardCharsets.UTF_8);
        log.info("Kekrop: wrote " + descriptors.size() + " config key(s) to '" + targetFile + "'.");
    }

    @NotNull
    private static String format(@NotNull List<KekropConfigKeyDescriptor> descriptors) {
        List<KekropConfigKeyDescriptor> sorted = new ArrayList<>(descriptors);
        sorted.sort(Comparator.comparing(KekropConfigKeyDescriptor::key));

        StringBuilder out = new StringBuilder();
        out.append(
                "# Generated by kekrop-maven-plugin (kekrop:config-example) - example kekrop.properties\n");
        out.append(
                "# for this application. Every key below is commented out; uncomment a line and set its\n");
        out.append(
                "# value to override the default. See the declaring module's own README for details.\n");

        String currentModule = null;
        for (KekropConfigKeyDescriptor descriptor : sorted) {
            String module = modulePrefix(descriptor.key());
            if (!module.equals(currentModule)) {
                out.append('\n');
                out.append("# ").append(module).append('\n');
                currentModule = module;
            }
            out.append("# ")
                    .append(descriptor.key())
                    .append(" (")
                    .append(descriptor.type())
                    .append("): ")
                    .append(descriptor.description())
                    .append('\n');
            out.append("# environment: ")
                    .append(environmentVariableName(descriptor.key()))
                    .append('\n');
            out.append('#')
                    .append(descriptor.key())
                    .append('=')
                    .append(descriptor.secret() ? "" : descriptor.defaultValue())
                    .append('\n');
        }
        return out.toString();
    }

    @NotNull
    private static String modulePrefix(@NotNull String fullKey) {
        return fullKey.substring(0, fullKey.indexOf('.'));
    }

    /**
     * Mirrors {@code org.kekrop.lifecycle.KekropConfigSource#environmentVariableName} exactly (every
     * {@code .}/{@code -} replaced with {@code _}, then upper-cased) - see this class's own Javadoc for
     * why the mapping is re-derived here rather than shared.
     */
    @NotNull
    private static String environmentVariableName(@NotNull String fullKey) {
        return fullKey.toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_');
    }
}
