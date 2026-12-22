package org.kekrop.maven;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.EngineLog;
import org.kekrop.engine.FileReplacement;

/**
 * Maven-agnostic seam that makes every
 * generated implementor of a {@code ServiceLoader}-discovered SPI (e.g. {@code
 * kekrop-database-core}'s {@code KekropEntityRegistrar}, {@code kekrop-web-core}'s {@code
 * KekropWebRouteRegistrar}) discoverable at runtime: it scans a module's own compiled output for
 * classes implementing one or more such interfaces and writes, per interface with at least one match,
 * the {@code META-INF/services} resource {@code ServiceLoader} itself requires.
 *
 * <p><b>Why this lives in the plugin, not the handler (MAVEN-PLUGIN-REGISTRAR-1).</b>
 * The engine writes {@code .class} files and nothing else, so the plugin, which already runs one step
 * later over the SAME compiled-output folder, is the place that emits a resource derived from that
 * output.
 *
 * <p><b>SPI-agnostic by construction.</b> This class knows nothing about any particular SPI
 * — every interface it scans for is passed in by the caller as an {@link Spi} descriptor (a pair of
 * plain {@link String} constants, never a compile-time type reference). {@code KekropMojo} is the one
 * place that decides WHICH interfaces this module cares about; that set is a small, fixed list of names
 * in the plugin, never discovered from a handler or any other channel.
 *
 * <p><b>Never classloads a candidate (load-bearing).</b> Every {@code .class} file under {@code
 * outputDirectory} is read as bytes and inspected with the JDK Class-File API ({@link ClassModel#interfaces()}) — the
 * plugin's own realm is not the application's, and classloading generated, user-adjacent code from the
 * plugin is exactly what the framework's build-time/runtime separation forbids (the same invariant
 * {@code HandlerDescriptorScanner} upholds for handler descriptors, {@code FRAMEWORK-MATCHING-2}).
 *
 * <p><b>Matches each SPI by its qualified name, never a codegen naming pattern.</b> A generated class's
 * own name (e.g. {@code <Entity>KekropRegistrar}) is the owning handler's own codegen detail; matching
 * on the interface a class implements, read structurally off its own constant pool, stays correct even
 * if that naming convention ever changes, and costs this module no compile-time dependency on any
 * module declaring one of these SPIs — every interface name here is a plain {@link String} constant.
 *
 * <p><b>One walk, not one per SPI.</b> Every {@code .class} file under {@code
 * outputDirectory} is read exactly once, however many SPIs are being scanned for; each candidate's own
 * declared-interfaces set is then tested against every {@link Spi} in the same pass. Re-walking the
 * whole output directory once per interface would be a straightforward waste on a large module.
 *
 * <p><b>{@code PristineStore} interaction: none (MAVEN-PLUGIN-REGISTRAR-13).</b> A service file is a plain
 * build OUTPUT, rewritten (or removed, if this run found no provider for that SPI) every run.
 */
public final class RegistrarServiceFileWriter {

    /** {@code .class} suffix every candidate file must carry; mirrors {@code KekropEngine}'s own convention. */
    private static final String CLASS_SUFFIX = ".class";

    /**
     * Non-class artifacts a plain compiled-output walk can carry that the Class-File API should never be
     * asked to parse as an ordinary class — the same exclusion {@code KekropEngine} itself applies to its
     * own {@code classesDir} walk.
     */
    private static final Set<String> NON_CLASS_ARTIFACTS =
            Set.of("module-info" + CLASS_SUFFIX, "package-info" + CLASS_SUFFIX);

    private RegistrarServiceFileWriter() {
        // Stateless utility; not instantiable.
    }

    /**
     * One {@code ServiceLoader}-discovered SPI this writer scans a compiled-output tree for — never a
     * compile-time reference to the actual interface (see the class Javadoc for why): both names are
     * plain strings, supplied by the caller. Both are required: a {@code null} name is rejected with
     * {@link NullPointerException}.
     *
     * @param internalName  the SPI's binary (slash-separated) internal name, exactly as {@link
     *                      ClassModel#interfaces()} reports it (e.g. {@code
     *                      "org/kekrop/database/core/metadata/KekropEntityRegistrar"})
     * @param qualifiedName the SPI's qualified name, dotted (e.g. {@code
     *                      "org.kekrop.database.core.metadata.KekropEntityRegistrar"}) — used only for
     *                      the resulting {@code META-INF/services} file's own name, and for the log
     *                      messages' simple-name suffix
     * @param companionResource a resource path relative to the compiled-output folder, generated alongside
     *                      this SPI's implementors by a handler (e.g. {@code
     *                      "META-INF/kekrop/database-tables.yaml"}); it is removed together with the stale
     *                      service file when the SPI has no implementor left, or {@code null} for none
     */
    public record Spi(
            @NotNull String internalName,
            @NotNull String qualifiedName,
            @Nullable String companionResource) {

        /**
         * An SPI with no companion resource.
         */
        public Spi(@NotNull String internalName, @NotNull String qualifiedName) {
            this(internalName, qualifiedName, null);
        }

        /**
         * Enforces the components' "never {@code null}" contract; no format check is made on either name.
         *
         * @throws NullPointerException if {@code internalName} or {@code qualifiedName} is {@code null}
         */
        public Spi {
            Objects.requireNonNull(internalName, "internalName");
            Objects.requireNonNull(qualifiedName, "qualifiedName");
        }

        /** The qualified name's own last segment, for a log message that names the SPI concisely. */
        @NotNull
        private String simpleName() {
            int lastDot = qualifiedName.lastIndexOf('.');
            return lastDot < 0 ? qualifiedName : qualifiedName.substring(lastDot + 1);
        }
    }

    /**
     * Scans {@code outputDirectory} once for classes implementing any of {@code spis} and (re)writes,
     * for each SPI that matched at least one class, the {@code META-INF/services/<qualified name>}
     * resource under it accordingly. Called once, after {@code KekropEngine.run(...)} has returned
     * successfully — never before, since a registrar the engine has not generated yet cannot be found.
     *
     * <p><b>Overwrite, never append, and deterministic content (MAVEN-PLUGIN-REGISTRAR-4).</b> Each SPI's
     * file is written fresh from THIS run's own scan, never merged with what a file already held, and its
     * qualified names are sorted lexicographically.
     *
     * <p><b>Zero matches for one SPI</b> removes a stale file a previous, different run of the same
     * {@code outputDirectory} may have left for THAT SPI — per SPI, never a global "nothing matched
     * anything" removal: a module can freely provide one SPI and not the other. The file's absence is
     * the correct, faithful state for a module with nothing to offer {@code ServiceLoader} for that
     * interface, exactly as "no providers" is a legitimate {@code KekropDatabase.open(...)}
     * configuration.
     *
     * @param outputDirectory the compiled-output root ({@code target/classes}) to scan and write into,
     *                        never {@code null}
     * @param log             the build log to report the outcome through (the plugin's existing Maven
     *                        log bridge), never {@code null}
     * @param spis            every SPI to scan for in this one pass, never {@code null}; an empty array
     *                        performs no walk and writes/removes nothing
     * @throws IOException on any failure walking, reading, deleting or writing under {@code
     *                     outputDirectory}
     * @throws NullPointerException if {@code outputDirectory}, {@code log} or {@code spis} is {@code null}
     */
    public static void write(
            @NotNull Path outputDirectory, @NotNull EngineLog log, @NotNull Spi... spis)
            throws IOException {
        Objects.requireNonNull(outputDirectory, "outputDirectory");
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(spis, "spis");
        if (spis.length == 0) {
            return;
        }

        Map<Spi, List<String>> foundBySpi = new LinkedHashMap<>();
        for (Spi spi : spis) {
            foundBySpi.put(spi, new ArrayList<>());
        }

        for (Path classFile : listClassFiles(outputDirectory)) {
            byte[] bytes = Files.readAllBytes(classFile);
            ClassModel model = ClassFile.of().parse(bytes);
            Set<String> declaredInterfaces = new HashSet<>();
            for (ClassEntry declared : model.interfaces()) {
                declaredInterfaces.add(declared.asInternalName());
            }
            for (Spi spi : spis) {
                if (declaredInterfaces.contains(spi.internalName())) {
                    foundBySpi.get(spi).add(model.thisClass().asInternalName().replace('/', '.'));
                }
            }
        }

        for (Map.Entry<Spi, List<String>> entry : foundBySpi.entrySet()) {
            List<String> registrars = entry.getValue();
            registrars.sort(Comparator.naturalOrder());
            writeOrRemove(outputDirectory, log, entry.getKey(), registrars);
        }
    }

    /**
     * (Re)writes {@code registrars} to {@code spi}'s own {@code META-INF/services} file, or removes a
     * stale one when {@code registrars} is empty — the per-SPI half of {@link #write}, applying the
     * overwrite/deterministic-content/stale-removal invariants documented there to exactly one SPI.
     */
    private static void writeOrRemove(
            @NotNull Path outputDirectory,
            @NotNull EngineLog log,
            @NotNull Spi spi,
            @NotNull List<String> registrars)
            throws IOException {
        Path serviceFile =
                outputDirectory
                        .resolve("META-INF")
                        .resolve("services")
                        .resolve(spi.qualifiedName());

        if (registrars.isEmpty()) {
            if (Files.deleteIfExists(serviceFile)) {
                log.info(
                        "Kekrop: no "
                                + spi.simpleName()
                                + " found under '"
                                + outputDirectory
                                + "' - removed the stale service file '"
                                + serviceFile
                                + "' left by an earlier run.");
            }
            // The companion belongs to the implementors: with none left, a description from an
            // earlier run
            // would advertise what the module no longer has.
            String companion = spi.companionResource();
            if (companion != null) {
                Path companionFile = outputDirectory.resolve(companion);
                if (Files.deleteIfExists(companionFile)) {
                    log.info(
                            "Kekrop: no "
                                    + spi.simpleName()
                                    + " found under '"
                                    + outputDirectory
                                    + "' - removed the stale companion resource '"
                                    + companionFile
                                    + "' left by an earlier run.");
                }
            }
            return;
        }

        StringBuilder content = new StringBuilder();
        registrars.forEach(registrar -> content.append(registrar).append(System.lineSeparator()));
        new FileReplacement(outputDirectory.resolveSibling("kekrop"))
                .replace(serviceFile, content.toString().getBytes(StandardCharsets.UTF_8));
        log.info(
                "Kekrop: wrote "
                        + registrars.size()
                        + " "
                        + spi.simpleName()
                        + " provider(s) to '"
                        + serviceFile
                        + "'.");
    }

    /**
     * Lists every {@code .class} file under {@code root} (excluding {@link #NON_CLASS_ARTIFACTS}), in no
     * particular order — {@link #write} sorts each SPI's own RESULT, not this listing, so the walk order
     * itself never matters. Returns an empty list when {@code root} does not exist.
     */
    @NotNull
    private static List<Path> listClassFiles(@NotNull Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(CLASS_SUFFIX))
                    .filter(path -> !NON_CLASS_ARTIFACTS.contains(path.getFileName().toString()))
                    .toList();
        }
    }
}
