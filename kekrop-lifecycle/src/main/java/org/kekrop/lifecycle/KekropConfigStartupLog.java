package org.kekrop.lifecycle;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.kekrop.logger.KekropLogger;

/**
 * The startup log of effective settings: once, after module discovery and before the first
 * {@link KekropModule#init(KekropModuleRegistry) init()} runs, logs every declared
 * {@link KekropConfigKeyDescriptor} key with its effective value and its {@link KekropConfigValueSource},
 * grouped by module prefix, and warns about a {@value KekropConfigSource#RESOURCE_NAME} entry declared by
 * no module, without ever failing startup over either (LIFECYCLE-CONFIGLOG-1, LIFECYCLE-CONFIGLOG-8).
 * <p>
 * Package-private: invoked only by {@link KekropLifecycle#start}.
 */
final class KekropConfigStartupLog {

    private static final KekropLogger LOG = KekropLogger.getLogger(KekropConfigStartupLog.class);

    private KekropConfigStartupLog() {
        // Utility class: logging the summary is a pure static operation with no state of its own to
        // hold.
        throw new AssertionError("KekropConfigStartupLog is not instantiable");
    }

    /**
     * Discovers every {@link KekropConfigKeyDescriptor} and reads {@value KekropConfigSource#RESOURCE_NAME}
     * from {@code classLoader}'s classpath, resolving against the real process environment
     * ({@link System#getenv()}), then logs the summary — see
     * {@link #log(List, Properties, Map)} for the exact behavior.
     *
     * @param classLoader the class loader to discover descriptors and the properties file from, never
     *                    {@code null}
     * @throws KekropLifecycleException if a descriptor is malformed, if the same key is declared by more
     *                                   than one descriptor ({@link KekropConfigDescriptorReader#load}),
     *                                   or if two or more of {@value KekropConfigSource#RESOURCE_NAME}'s
     *                                   own keys collide on the same environment variable name
     *                                   (LIFECYCLE-CONFIGLOG-7)
     * @throws NullPointerException     if {@code classLoader} is {@code null}
     */
    static void log(@NotNull ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        List<KekropConfigKeyDescriptor> descriptors =
                KekropConfigDescriptorReader.load(classLoader);
        Properties fileProperties =
                KekropConfigSource.readClasspathProperties(classLoader).properties();
        log(descriptors, fileProperties, System.getenv());
    }

    /**
     * Variant of {@link #log(ClassLoader)} taking the already-discovered descriptors,
     * the already-loaded {@value KekropConfigSource#RESOURCE_NAME} content and the environment directly.
     * <p>
     * Logs one line per declared key, sorted by key, with the value of a secret key masked as
     * {@code "****"} (LIFECYCLE-CONFIGLOG-2, LIFECYCLE-CONFIGLOG-3), then one warning per
     * {@code fileProperties} key declared by no descriptor, sorted, without failing.
     *
     * @param descriptors    every declared config key, never {@code null}
     * @param fileProperties the loaded (possibly empty) {@value KekropConfigSource#RESOURCE_NAME} content,
     *                       never {@code null}
     * @param environment    the environment to resolve overrides from, never {@code null}
     * @throws KekropLifecycleException if two or more of {@code fileProperties}'s own keys collide on the
     *                                   same environment variable name
     * @throws NullPointerException     if {@code descriptors}, {@code fileProperties} or
     *                                  {@code environment} is {@code null}
     */
    static void log(
            @NotNull List<KekropConfigKeyDescriptor> descriptors,
            @NotNull Properties fileProperties,
            @NotNull Map<String, String> environment) {
        Objects.requireNonNull(descriptors, "descriptors");
        Objects.requireNonNull(fileProperties, "fileProperties");
        Objects.requireNonNull(environment, "environment");

        List<KekropConfigKeyDescriptor> sorted = new ArrayList<>(descriptors);
        sorted.sort(Comparator.comparing(KekropConfigKeyDescriptor::key));

        Map<String, KekropConfigSource> sourceByPrefix = new TreeMap<>();
        Set<String> declaredKeys = new TreeSet<>();
        for (KekropConfigKeyDescriptor descriptor : sorted) {
            declaredKeys.add(descriptor.key());
            String prefix = prefixOf(descriptor.key());
            KekropConfigSource source =
                    sourceByPrefix.computeIfAbsent(
                            prefix,
                            p ->
                                    KekropConfigSource.fromLoadedProperties(
                                            fileProperties, environment, p));
            KekropConfigSource.Resolved resolved =
                    source.resolveWithSource(
                            withoutPrefix(descriptor.key(), prefix), descriptor.defaultValue());
            String displayValue = descriptor.secret() ? "****" : resolved.value();
            LOG.info(
                    "config["
                            + prefix
                            + "]: "
                            + descriptor.key()
                            + " = "
                            + displayValue
                            + " ("
                            + label(resolved.source())
                            + ")");
        }

        for (String fileKey : new TreeSet<>(fileProperties.stringPropertyNames())) {
            if (!declaredKeys.contains(fileKey)) {
                LOG.warn(
                        "config: unknown key '"
                                + fileKey
                                + "' in "
                                + KekropConfigSource.RESOURCE_NAME
                                + " - declared by no module (typo?).");
            }
        }
    }

    @NotNull
    private static String label(@NotNull KekropConfigValueSource source) {
        return switch (source) {
            case ENVIRONMENT -> "environment";
            case FILE -> KekropConfigSource.RESOURCE_NAME;
            case DEFAULT -> "default";
        };
    }

    @NotNull
    private static String prefixOf(@NotNull String fullKey) {
        return fullKey.substring(0, fullKey.indexOf('.'));
    }

    @NotNull
    private static String withoutPrefix(@NotNull String fullKey, @NotNull String prefix) {
        return fullKey.substring(prefix.length() + 1);
    }
}
