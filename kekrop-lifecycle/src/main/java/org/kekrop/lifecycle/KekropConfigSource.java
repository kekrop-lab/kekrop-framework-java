package org.kekrop.lifecycle;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.logger.KekropLogger;

/**
 * The application-wide config source every module's own loader reads through (LIFECYCLE-CONFIG-1): one
 * shared {@value #RESOURCE_NAME} file on the classpath, per-module {@code prefix} scoping, and a mandatory
 * environment-variable override.
 * <p>
 * Precedence, fixed:
 *
 * <pre>    environment variable  -&gt;  {@value #RESOURCE_NAME} file  -&gt;  caller default</pre>
 * <p>
 * Name mapping and the refusal of colliding names: LIFECYCLE-CONFIG-7, LIFECYCLE-CONFIG-9. At most one
 * {@value #RESOURCE_NAME} may be visible on the classpath, judged on a canonicalized location form
 * (LIFECYCLE-CLASSPATH-2, LIFECYCLE-CLASSPATH-8). {@link #load} logs exactly one resolution line per call
 * (LIFECYCLE-CLASSPATH-7).
 * <p>
 * This class never creates, resolves or injects anything: a caller wanting a typed value parses the
 * returned {@link String} itself, and the decision to fall back to this class belongs to the consuming
 * module (LIFECYCLE-CONFIG-19).
 */
public final class KekropConfigSource {

    private static final KekropLogger LOG = KekropLogger.getLogger(KekropConfigSource.class);

    /**
     * The single, application-wide properties file every module's own loader reads through this class,
     * resolved from the classpath root. Its absence is not an error (LIFECYCLE-CLASSPATH-1).
     */
    public static final String RESOURCE_NAME = "kekrop.properties";

    @NotNull private final Properties fileProperties;
    @NotNull private final Map<String, String> environment;
    @NotNull private final String prefix;

    private KekropConfigSource(
            @NotNull Properties fileProperties,
            @NotNull Map<String, String> environment,
            @NotNull String prefix) {
        // Refused before anything else is built: every entry point goes through this one
        // constructor, so
        // the collision rule applies identically to a real classpath file and to a stand-in
        // (LIFECYCLE-CONFIG-23).
        requireNoCollidingEnvironmentVariableNames(fileProperties);
        // Snapshot, not a live reference: a mutable Properties the caller keeps mutating must not
        // change
        // what an already-built source resolves.
        this.fileProperties = copyProperties(fileProperties);
        // Snapshot, not a live reference. Map.copyOf deliberately rejects a null key or value (see
        // the
        // NullPointerException of load): a null-valued entry would otherwise resolve like an absent
        // one, silently.
        this.environment = Map.copyOf(environment);
        this.prefix = prefix;
    }

    /**
     * Copies {@code source} into a fresh {@link Properties} instance holding the identical key/value pairs
     * {@link Properties#stringPropertyNames()} already exposes — a snapshot, not a live reference, by the
     * same reasoning {@link Map#copyOf} applies to {@code environment} above. Enumerating through
     * {@code stringPropertyNames()} (rather than a raw {@code putAll}) also flattens any {@code defaults}
     * chain a caller-supplied {@link Properties} instance might carry into direct entries — this class
     * only ever reads through {@code stringPropertyNames()}/{@code getProperty()} itself, so the copy is
     * observably identical either way.
     */
    @NotNull
    private static Properties copyProperties(@NotNull Properties source) {
        Properties copy = new Properties();
        for (String key : source.stringPropertyNames()) {
            copy.setProperty(key, source.getProperty(key));
        }
        return copy;
    }

    /**
     * Loads {@value #RESOURCE_NAME} from {@code classLoader}'s classpath (absent entirely is tolerated)
     * and returns a source scoped to {@code prefix}, reading {@link System#getenv()} and logging its one
     * resolution line through {@link KekropLogger}; see {@link #load(ClassLoader, String, Map)}.
     *
     * @param classLoader the class loader to resolve {@value #RESOURCE_NAME} from, never {@code null}
     * @param prefix      this module's own key prefix (e.g. {@code "database"}), never {@code null} or
     *                    blank
     * @return a config source reading {@code prefix.<key>} entries, never {@code null}
     * @throws KekropLifecycleException if more than one distinct {@value #RESOURCE_NAME} location is
     *                                   found on the classpath, if two or more of its keys map to the same
     *                                   environment variable name, or if the one location found cannot be
     *                                   read as a {@link Properties} file
     * @throws NullPointerException     if {@code classLoader} or {@code prefix} is {@code null}
     * @throws IllegalArgumentException if {@code prefix} is blank
     */
    @NotNull
    public static KekropConfigSource load(
            @NotNull ClassLoader classLoader, @NotNull String prefix) {
        return load(classLoader, prefix, System.getenv());
    }

    /**
     * Loads {@value #RESOURCE_NAME} from {@code classLoader}'s classpath (absent entirely is tolerated)
     * and returns a source scoped to {@code prefix}, resolving the override half against
     * {@code environment} rather than {@link System#getenv()} (LIFECYCLE-CONFIG-13).
     * <p>
     * Logs exactly one line through {@link KekropLogger}, for the given {@code prefix} only: whether the
     * file was found, its location when it was, and how many of the prefix's file entries the environment
     * overrides (LIFECYCLE-CLASSPATH-7, LIFECYCLE-CLASSPATH-15).
     *
     * @param classLoader the class loader to resolve {@value #RESOURCE_NAME} from, never {@code null}
     * @param prefix      this module's own key prefix (e.g. {@code "database"}), never {@code null} or
     *                    blank
     * @param environment the environment variables to resolve overrides from — normally
     *                    {@link System#getenv()}; a caller (or a test) supplies its own map here instead
     *                    of reaching for the real process environment, never {@code null} and never
     *                    containing a {@code null} key or a {@code null} value (both rejected, see
     *                    {@code @throws} below). Copied into an immutable snapshot at this call — a
     *                    mutable map the caller keeps mutating afterward never changes what the returned
     *                    source resolves.
     * @return a config source reading {@code prefix.<key>} entries, never {@code null}
     * @throws KekropLifecycleException if more than one distinct {@value #RESOURCE_NAME} location is
     *                                   found on the classpath, if two or more of its keys map to the same
     *                                   environment variable name, or if the one location found cannot be
     *                                   read as a {@link Properties} file
     * @throws NullPointerException     if {@code classLoader}, {@code prefix} or {@code environment} is
     *                                   {@code null}, or if {@code environment} contains a
     *                                   {@code null} key or a {@code null} value — the latter a deliberate
     *                                   fail-fast choice (the snapshot is taken via {@link Map#copyOf}),
     *                                   not an incidental side effect: {@link System#getenv()} itself can
     *                                   never contain one, and a {@code null}-valued entry would
     *                                   otherwise resolve identically to an absent one throughout this
     *                                   class (see {@link #get(String)}), silently rather than by a
     *                                   caller's actual choice
     * @throws IllegalArgumentException if {@code prefix} is blank
     */
    @NotNull
    public static KekropConfigSource load(
            @NotNull ClassLoader classLoader,
            @NotNull String prefix,
            @NotNull Map<String, String> environment) {
        Objects.requireNonNull(classLoader, "classLoader");
        requireNonBlankPrefix(prefix);
        Objects.requireNonNull(environment, "environment");
        ClasspathProperties loaded = readClasspathProperties(classLoader);
        logResolution(prefix, loaded.found(), loaded.location(), loaded.properties(), environment);
        return new KekropConfigSource(loaded.properties(), environment, prefix);
    }

    /**
     * Test seam: builds a source from an already-populated {@link Properties} instance directly, so the
     * precedence and name-mapping logic is exercisable without touching the classpath. It substitutes the
     * file side too, which the classpath-backed {@code load} cannot.
     *
     * @param fileProperties the stand-in for the loaded {@value #RESOURCE_NAME} file, never {@code null};
     *                       copied into a private snapshot at this call, the same as {@code environment}
     * @param environment    the stand-in for {@link System#getenv()}, never {@code null} and never
     *                       containing a {@code null} key or a {@code null} value (both rejected, see
     *                       {@code @throws} below); copied into an immutable snapshot at this call, the
     *                       same as {@link #load} does
     * @param prefix         this module's own key prefix, never {@code null} or blank
     * @return a config source over the given stand-ins, never {@code null}
     * @throws NullPointerException     if {@code fileProperties}, {@code environment} or {@code prefix}
     *                                   is {@code null}, or if {@code environment} contains a
     *                                   {@code null} key or a {@code null} value — see the identical
     *                                   {@code @throws} on
     *                                   {@link #load(ClassLoader, String, Map)} for
     *                                   why
     * @throws IllegalArgumentException if {@code prefix} is blank
     * @throws KekropLifecycleException if two or more of {@code fileProperties}'s own keys map to the
     *                                   same environment variable name
     */
    @NotNull
    static KekropConfigSource forTesting(
            @NotNull Properties fileProperties,
            @NotNull Map<String, String> environment,
            @NotNull String prefix) {
        Objects.requireNonNull(fileProperties, "fileProperties");
        Objects.requireNonNull(environment, "environment");
        requireNonBlankPrefix(prefix);
        return new KekropConfigSource(fileProperties, environment, prefix);
    }

    /**
     * Package-private production factory, distinct from the test seam {@link #forTesting}: builds a source
     * over an already-loaded {@code fileProperties} instance for one module {@code prefix}, without
     * re-reading {@value #RESOURCE_NAME} from the classpath (LIFECYCLE-CONFIG-22). Used by
     * {@link KekropConfigStartupLog}.
     *
     * @param fileProperties the already-loaded {@value #RESOURCE_NAME} content (or an empty
     *                       {@link Properties} when none was found), never {@code null}
     * @param environment    the environment to resolve overrides from, never {@code null}
     * @param prefix         this source's own key prefix, never {@code null} or blank
     * @return a config source over the given, already-loaded properties, never {@code null}
     * @throws NullPointerException     if {@code fileProperties}, {@code environment} or {@code prefix}
     *                                   is {@code null}, or if {@code environment} contains a
     *                                   {@code null} key or a {@code null} value
     * @throws IllegalArgumentException if {@code prefix} is blank
     * @throws KekropLifecycleException if two or more of {@code fileProperties}'s own keys map to the
     *                                   same environment variable name
     */
    @NotNull
    static KekropConfigSource fromLoadedProperties(
            @NotNull Properties fileProperties,
            @NotNull Map<String, String> environment,
            @NotNull String prefix) {
        Objects.requireNonNull(fileProperties, "fileProperties");
        Objects.requireNonNull(environment, "environment");
        requireNonBlankPrefix(prefix);
        return new KekropConfigSource(fileProperties, environment, prefix);
    }

    private static void requireNonBlankPrefix(@NotNull String prefix) {
        Objects.requireNonNull(prefix, "prefix");
        if (prefix.isBlank()) {
            throw new IllegalArgumentException("prefix must not be blank.");
        }
    }

    /**
     * Refuses {@code fileProperties} outright when two or more of its keys, anywhere in the file, map to
     * the same {@link #environmentVariableName(String) environment variable name} (LIFECYCLE-CONFIG-9):
     * {@code a-b.c} and {@code a.b.c} both map to {@code A_B_C}.
     *
     * @param fileProperties the file (or {@link #forTesting} stand-in) content to check, never
     *                        {@code null}
     * @throws KekropLifecycleException naming both colliding keys and the environment variable name they
     *                                   share
     */
    private static void requireNoCollidingEnvironmentVariableNames(
            @NotNull Properties fileProperties) {
        Map<String, String> keyByVariableName = new HashMap<>();
        for (String key : fileProperties.stringPropertyNames()) {
            String variableName = environmentVariableName(key);
            String existingKey = keyByVariableName.putIfAbsent(variableName, key);
            if (existingKey != null) {
                throw new KekropLifecycleException(
                        "Keys '"
                                + existingKey
                                + "' and '"
                                + key
                                + "' in '"
                                + RESOURCE_NAME
                                + "' both map to the environment variable '"
                                + variableName
                                + "' - rename one of them.");
            }
        }
    }

    /**
     * The result of resolving {@value #RESOURCE_NAME} against a class loader: the loaded (possibly
     * empty) {@link Properties}, whether the resource was actually present (an absent and a genuinely
     * empty file both load as "no entries"), and, when present, the classpath {@code location} of the one
     * file read, {@code null} when {@code found} is {@code false}.
     * <p>
     * Package-private: {@link KekropConfigStartupLog} reads {@value #RESOURCE_NAME} once, the same way
     * {@link #load} does, before building one source per declared module prefix via
     * {@link #fromLoadedProperties}.
     */
    record ClasspathProperties(
            @NotNull Properties properties, boolean found, @Nullable String location) {}

    /**
     * One {@value #RESOURCE_NAME} location as {@code classLoader} reported it, paired with the canonical
     * form {@link #canonicalLocationForm} derived from it: the form compared for dedup and named in a
     * refusal message and in the startup log.
     */
    private record CanonicalLocation(@NotNull URL url, @NotNull String canonicalForm) {}

    /**
     * Reads {@value #RESOURCE_NAME} from every distinct location {@code classLoader} reports it under,
     * never the first match. Zero locations is tolerated; exactly one is read; more than one distinct
     * location refuses before anything is read, naming every location found.
     *
     * @throws KekropLifecycleException if more than one distinct location is found, or if enumerating or
     *                                   reading the one location found fails
     */
    @NotNull
    static ClasspathProperties readClasspathProperties(@NotNull ClassLoader classLoader) {
        List<CanonicalLocation> locations = distinctResourceLocations(classLoader);
        if (locations.size() > 1) {
            throw new KekropLifecycleException(tooManyLocationsMessage(locations));
        }
        if (locations.isEmpty()) {
            return new ClasspathProperties(new Properties(), false, null);
        }
        CanonicalLocation location = locations.getFirst();
        Properties properties = new Properties();
        try (InputStream in = location.url().openStream()) {
            properties.load(in);
        } catch (IOException e) {
            throw new KekropLifecycleException(
                    "Failed to read '" + RESOURCE_NAME + "' from the classpath.", e);
        }
        return new ClasspathProperties(properties, true, location.canonicalForm());
    }

    /**
     * Enumerates every {@value #RESOURCE_NAME} resource {@code classLoader} reports, deduplicated by
     * {@link #canonicalLocationForm} — the same location reported more than once (one directory or jar on
     * the classpath twice) is one file, never a failure.
     * <p>
     * Deduplicates on the canonical form, never {@link URL#equals(Object)}, which resolves the host via a
     * blocking DNS lookup. A {@link LinkedHashMap} keyed on the canonical form keeps first-seen order, so
     * the refusal message and the location read are deterministic (LIFECYCLE-CLASSPATH-16).
     *
     * @throws KekropLifecycleException if enumerating the classpath itself fails with an {@link IOException}
     */
    @NotNull
    private static List<CanonicalLocation> distinctResourceLocations(
            @NotNull ClassLoader classLoader) {
        Enumeration<URL> resources;
        try {
            resources = classLoader.getResources(RESOURCE_NAME);
        } catch (IOException e) {
            throw new KekropLifecycleException(
                    "Failed to enumerate '" + RESOURCE_NAME + "' on the classpath.", e);
        }
        Map<String, CanonicalLocation> distinctByCanonicalForm = new LinkedHashMap<>();
        while (resources.hasMoreElements()) {
            URL resource = resources.nextElement();
            String canonicalForm = canonicalLocationForm(resource);
            distinctByCanonicalForm.putIfAbsent(
                    canonicalForm, new CanonicalLocation(resource, canonicalForm));
        }
        return new ArrayList<>(distinctByCanonicalForm.values());
    }

    /**
     * Computes the form a classpath location is compared, reported and logged under
     * (LIFECYCLE-CLASSPATH-8). A {@code file:} URL canonicalizes via {@link #tryCanonicalFilePath}; a
     * {@code jar:file:...!/entry} URL canonicalizes the jar file's own path the same way and keeps the
     * {@code !/entry} suffix verbatim (see {@link #tryCanonicalJarForm}); every other protocol, and any
     * canonicalization failure, falls back to {@link URL#toExternalForm()}. Never throws.
     */
    @NotNull
    private static String canonicalLocationForm(@NotNull URL location) {
        String canonical =
                switch (location.getProtocol()) {
                    case "file" -> tryCanonicalFilePath(location);
                    case "jar" -> tryCanonicalJarForm(location);
                    default -> null;
                };
        return canonical != null ? canonical : location.toExternalForm();
    }

    /**
     * Canonicalizes a {@code file:} location via {@link Path#toRealPath}, which resolves symlinks and asks
     * the filesystem for the on-disk spelling (case included, on a filesystem that folds it). Returns the
     * real path's {@link URI} as text, or {@code null} on any failure, so the caller falls back to the
     * uncanonicalized form rather than throwing out of dedup.
     */
    @Nullable
    private static String tryCanonicalFilePath(@NotNull URL fileUrl) {
        try {
            return Path.of(fileUrl.toURI()).toRealPath().toUri().toString();
        } catch (IOException | URISyntaxException | IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Canonicalizes a {@code jar:file:...!/entry} location by canonicalizing only the jar file's own path
     * (via {@link #tryCanonicalFilePath}) and keeping the {@code !/entry} suffix — an in-archive entry name,
     * never a filesystem path, so it is compared exactly as spelled. Returns {@code null} (never throws) for
     * a {@code jar:} URL with no {@code !/} separator, one whose inner URL is not itself {@code file:}, or
     * one whose jar file path fails to canonicalize.
     */
    @Nullable
    private static String tryCanonicalJarForm(@NotNull URL jarUrl) {
        String external = jarUrl.toExternalForm();
        int entrySeparator = external.indexOf("!/");
        if (entrySeparator < 0) {
            return null;
        }
        String innerUrlText = external.substring("jar:".length(), entrySeparator);
        String entrySuffix = external.substring(entrySeparator);
        URL innerUrl;
        try {
            innerUrl = URI.create(innerUrlText).toURL();
        } catch (IllegalArgumentException | MalformedURLException e) {
            return null;
        }
        if (!"file".equals(innerUrl.getProtocol())) {
            return null;
        }
        String canonicalInner = tryCanonicalFilePath(innerUrl);
        return canonicalInner != null ? "jar:" + canonicalInner + entrySuffix : null;
    }

    @NotNull
    private static String tooManyLocationsMessage(@NotNull List<CanonicalLocation> locations) {
        StringBuilder message =
                new StringBuilder("More than one '")
                        .append(RESOURCE_NAME)
                        .append("' found on the classpath: ");
        for (int i = 0; i < locations.size(); i++) {
            if (i > 0) {
                message.append(", ");
            }
            message.append(locations.get(i).canonicalForm());
        }
        message.append(". Keep exactly one '")
                .append(RESOURCE_NAME)
                .append(
                        "' on the classpath and override values through environment variables instead of a second file.");
        return message.toString();
    }

    /**
     * Computes and emits the one resolution line {@link #load} documents. Package-private so the message
     * text and the found/not-found branching can be driven without a real classpath resource.
     *
     * @param prefix         this module's own key prefix, never {@code null}
     * @param fileFound      whether {@value #RESOURCE_NAME} was found on the classpath
     * @param location       the classpath location of the file actually read, {@code null}
     *                       when {@code fileFound} is {@code false}
     * @param fileProperties the loaded (possibly empty) file properties, never {@code null}
     * @param environment    the environment to check each file entry against, never {@code null}
     */
    static void logResolution(
            @NotNull String prefix,
            boolean fileFound,
            @Nullable String location,
            @NotNull Properties fileProperties,
            @NotNull Map<String, String> environment) {
        if (!fileFound) {
            LOG.info(
                    "config["
                            + prefix
                            + "]: no '"
                            + RESOURCE_NAME
                            + "' on the classpath; this module resolves from the environment and its own defaults only.");
            return;
        }
        int overriddenCount = countOverriddenFileKeys(prefix, fileProperties, environment);
        LOG.info(
                "config["
                        + prefix
                        + "]: '"
                        + RESOURCE_NAME
                        + "' found on the classpath at "
                        + location
                        + ", "
                        + overriddenCount
                        + " of this module's own value(s) overridden from the environment.");
    }

    /**
     * Counts, among {@code fileProperties}'s own keys under {@code prefix + "."}, how many are overridden
     * by a matching environment variable — see
     * {@link #load(ClassLoader, String, Map)}'s own javadoc for exactly what this
     * count does and does not measure.
     */
    private static int countOverriddenFileKeys(
            @NotNull String prefix,
            @NotNull Properties fileProperties,
            @NotNull Map<String, String> environment) {
        String ownPrefix = prefix + ".";
        int overriddenCount = 0;
        for (String fileKey : fileProperties.stringPropertyNames()) {
            if (fileKey.startsWith(ownPrefix)
                    && environment.get(environmentVariableName(fileKey)) != null) {
                overriddenCount++;
            }
        }
        return overriddenCount;
    }

    /**
     * Reads {@code prefix.key}, in the documented precedence: the environment variable
     * {@link #environmentVariableName(String) mapped from} {@code prefix.key} first, then the
     * {@value #RESOURCE_NAME} file entry, and {@link Optional#empty()} when neither source supplies one.
     *
     * @param key the key, without this source's own prefix (e.g. {@code "password"}), never
     *            {@code null} or blank
     * @return the resolved value, or {@link Optional#empty()} if neither source supplies one, never
     *         {@code null}
     * @throws NullPointerException     if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is blank
     */
    @NotNull
    public Optional<String> get(@NotNull String key) {
        return Optional.ofNullable(resolveRaw(key).value());
    }

    /**
     * Reads {@code prefix.key} exactly like {@link #get(String)}, falling back to {@code defaultValue} —
     * the caller's own "framework default", the third and last step of the documented precedence — when
     * neither the environment nor the file supplies one.
     *
     * @param key          the key, without this source's own prefix, never {@code null} or blank
     * @param defaultValue the value to return when neither source supplies one, never {@code null}
     * @return the resolved value, or {@code defaultValue}, never {@code null}
     * @throws NullPointerException     if {@code key} or {@code defaultValue} is {@code null}
     * @throws IllegalArgumentException if {@code key} is blank
     */
    @NotNull
    public String get(@NotNull String key, @NotNull String defaultValue) {
        Objects.requireNonNull(defaultValue, "defaultValue");
        return get(key).orElse(defaultValue);
    }

    /**
     * Resolves {@code prefix.key} exactly like {@link #get(String, String)}, additionally reporting which
     * of the three precedence steps supplied the returned value: the environment, the
     * {@value #RESOURCE_NAME} file, or {@code defaultValue} itself.
     *
     * @param key          the key, without this source's own prefix, never {@code null} or blank
     * @param defaultValue the value (and {@link KekropConfigValueSource#DEFAULT}) to return when neither
     *                     the environment nor the file supplies one, never {@code null}
     * @return the resolved value paired with its source, never {@code null}
     * @throws NullPointerException     if {@code key} or {@code defaultValue} is {@code null}
     * @throws IllegalArgumentException if {@code key} is blank
     */
    @NotNull
    public Resolved resolveWithSource(@NotNull String key, @NotNull String defaultValue) {
        Objects.requireNonNull(defaultValue, "defaultValue");
        RawResolution raw = resolveRaw(key);
        return raw.value() != null
                ? new Resolved(raw.value(), raw.source())
                : new Resolved(defaultValue, KekropConfigValueSource.DEFAULT);
    }

    /**
     * The result of {@link #resolveWithSource(String, String)}: the resolved value paired with which
     * precedence step supplied it. Construction throws a {@link NullPointerException} if either
     * component is {@code null}.
     *
     * @param value  the resolved value, never {@code null}
     * @param source which precedence step supplied {@code value}, never {@code null}
     */
    public record Resolved(@NotNull String value, @NotNull KekropConfigValueSource source) {
        public Resolved {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(source, "source");
        }
    }

    /**
     * The un-defaulted resolution outcome shared by {@link #get(String)} and
     * {@link #resolveWithSource(String, String)}: {@code value} is {@code null} exactly when neither the
     * environment nor the file supplied one, in which case {@code source} is always
     * {@link KekropConfigValueSource#DEFAULT} — a placeholder each caller interprets its own way
     * ({@link #get(String)} as {@link Optional#empty()}, {@link #resolveWithSource(String, String)} as
     * the caller's own default paired with {@code DEFAULT}).
     */
    private record RawResolution(@Nullable String value, @NotNull KekropConfigValueSource source) {}

    @NotNull
    private RawResolution resolveRaw(@NotNull String key) {
        String fullKey = fullKey(key);
        String fromEnvironment = environment.get(environmentVariableName(fullKey));
        if (fromEnvironment != null) {
            return new RawResolution(fromEnvironment, KekropConfigValueSource.ENVIRONMENT);
        }
        String fromFile = fileProperties.getProperty(fullKey);
        if (fromFile != null) {
            return new RawResolution(fromFile, KekropConfigValueSource.FILE);
        }
        return new RawResolution(null, KekropConfigValueSource.DEFAULT);
    }

    @NotNull
    private String fullKey(@NotNull String key) {
        Objects.requireNonNull(key, "key");
        if (key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank.");
        }
        return prefix + "." + key;
    }

    /**
     * Maps a {@code prefix.key}-shaped file key to its environment-variable name: every {@code .} and
     * {@code -} replaced with {@code _}, then upper-cased (e.g. {@code database.pool-size} &#8594;
     * {@code DATABASE_POOL_SIZE}), LIFECYCLE-CONFIG-7. Package-private so the mapping is exercisable
     * directly.
     *
     * @param fullKey the already-prefixed key (e.g. {@code "database.pool-size"}), never {@code null}
     * @return the mapped environment variable name, never {@code null}
     */
    @NotNull
    static String environmentVariableName(@NotNull String fullKey) {
        return fullKey.toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_');
    }
}
