package org.kekrop.database.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.lifecycle.KekropConfigSource;

/**
 * Loads a {@link KekropDatabaseConfig} from a {@code .properties} file ({@code
 * DATABASE-CORE-CONFIG-7}): the JDK {@link Properties} format, no configuration library — core
 * stays "depends on api only".
 *
 * <p><b>Recognized keys.</b> {@value #KEY_URL} (required), {@value #KEY_USER}, {@value #KEY_PASSWORD},
 * {@value #KEY_DIALECT} (each optional, omitted = {@code null}), {@value #KEY_NAME} (optional, default
 * {@link KekropDatabaseConfig#DEFAULT_NAME}), {@value #KEY_TABLE_NAME_PREFIX} (optional, default {@link
 * KekropDatabaseConfig#DEFAULT_TABLE_NAME_PREFIX}), {@value #KEY_POOL_SIZE} (optional integer, default
 * {@link KekropDatabaseConfig#DEFAULT_POOL_SIZE}), {@value #KEY_SCHEMA_DROP_ORPHANS} (optional boolean —
 * exactly {@code "true"} or {@code "false"}, case-insensitive — default {@link
 * KekropDatabaseConfig#DEFAULT_SCHEMA_DROP_ORPHANS}), {@value #KEY_SCHEMA_CHANGES} (optional — exactly
 * {@code "strict"} or {@code "auto"}, case-insensitive — default {@link
 * KekropDatabaseConfig#DEFAULT_SCHEMA_CHANGES}; {@link #tryLoad} also honours the environment override
 * {@code DATABASE_SCHEMA_CHANGES} through {@link KekropConfigSource}'s name mapping). Values are checked
 * only for parseability here — the {@link KekropDatabaseConfig} compact constructor enforces the actual
 * invariants (e.g. a non-blank {@code url}, {@code poolSize >= 1}).
 *
 * <p><b>{@link #tryLoad} reads the same keys through the shared {@link KekropConfigSource} instead of a
 * standalone {@code .properties} file.</b> It is {@code KekropDatabaseModule}'s config-loading
 * fallback (same shape as {@code KekropWebConfigLoader} in {@code kekrop-web-core}). Unlike that
 * sibling, {@value #KEY_URL} has no sensible default, so {@link #tryLoad} returns {@link Optional#empty}
 * rather than a config when the source supplies none — never a config half-filled with a placeholder
 * URL.
 *
 * <p>Not instantiable — every member is static.
 */
public final class KekropDatabaseConfigLoader {

    /** This module's own {@link KekropConfigSource} prefix. */
    public static final @NotNull String PREFIX = "database";

    static final String KEY_URL = "url";
    static final String KEY_USER = "user";
    static final String KEY_PASSWORD = "password";
    static final String KEY_DIALECT = "dialect";
    static final String KEY_NAME = "name";
    static final String KEY_TABLE_NAME_PREFIX = "table-name-prefix";
    static final String KEY_POOL_SIZE = "pool-size";
    static final String KEY_SCHEMA_DROP_ORPHANS = "schema-drop-orphans";
    static final String KEY_SCHEMA_CHANGES = "schema-changes";

    private KekropDatabaseConfigLoader() {}

    /**
     * Reads {@code propertiesFile} as a {@link Properties} file and builds the resulting {@link
     * KekropDatabaseConfig}.
     *
     * @param propertiesFile the {@code .properties} file to read, never {@code null}
     * @return the loaded configuration, never {@code null}
     * @throws NullPointerException    if {@code propertiesFile} is {@code null}
     * @throws KekropDatabaseException if the file cannot be read, {@value #KEY_URL} is missing, a
     *                                 present {@value #KEY_POOL_SIZE} is not an integer, a present
     *                                 {@value #KEY_SCHEMA_DROP_ORPHANS} is neither {@code "true"} nor
     *                                 {@code "false"}, a present {@value #KEY_SCHEMA_CHANGES} is neither
     *                                 {@code "strict"} nor {@code "auto"}, or the {@link
     *                                 KekropDatabaseConfig} constructor rejects the result
     */
    public static @NotNull KekropDatabaseConfig load(@NotNull Path propertiesFile) {
        Objects.requireNonNull(propertiesFile, "propertiesFile");

        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(propertiesFile)) {
            properties.load(in);
        } catch (IOException e) {
            throw new KekropDatabaseException(
                    "Failed to read database configuration from '" + propertiesFile + "'.", e);
        }
        return fromProperties(properties);
    }

    /**
     * Loads this module's {@link KekropDatabaseConfig} through the shared {@link KekropConfigSource} at
     * {@value #PREFIX} — {@code KekropDatabaseModule}'s fallback when the application never put a
     * {@link KekropDatabaseConfig} into the registry. Resolves overrides against the real process
     * environment ({@link System#getenv}).
     *
     * @param classLoader the class loader to resolve {@value KekropConfigSource#RESOURCE_NAME},
     *                    never {@code null}
     * @return the loaded configuration, or {@link Optional#empty} if the source (environment, file, or
     *         both) supplies no {@value #KEY_URL} — the one key with no sensible default — never
     *         {@code null}
     * @throws NullPointerException    if {@code classLoader} is {@code null}
     * @throws KekropDatabaseException if a present {@value #KEY_POOL_SIZE} value fails to parse as an
     *                                 integer, or a present {@value #KEY_SCHEMA_DROP_ORPHANS}/{@value
     *                                 #KEY_SCHEMA_CHANGES} value fails to parse as its target type
     * @throws org.kekrop.lifecycle.KekropLifecycleException if {@link KekropConfigSource#load(ClassLoader,
     *         String)} rejects the classpath (several {@value KekropConfigSource#RESOURCE_NAME}
     *         locations, colliding environment names, or an unreadable file), propagated unchanged
     */
    public static @NotNull Optional<KekropDatabaseConfig> tryLoad(
            @NotNull ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        return tryFromConfigSource(KekropConfigSource.load(classLoader, PREFIX));
    }

    /**
     * Test seam: like {@link #tryLoad(ClassLoader)}, but resolves environment overrides against a
     * caller-supplied {@code environment} map instead of the real, process-wide {@link System#getenv},
     * which a test cannot substitute.
     *
     * <p><b>Public, not package-private,</b> for the same structural reason as {@link
     * #tryLoad(ClassLoader)}: a caller, {@code KekropDatabaseModule}'s package-private {@code
     * resolveConfig(registry, classLoader, environment)}, lives in another package
     * ({@code org.kekrop.database.core}).
     *
     * <p><b>Production code never calls this overload</b>; {@code KekropDatabaseModule#init} uses {@link
     * #tryLoad(ClassLoader)}. The overload exists so tests are deterministic whatever the build machine
     * exports.
     *
     * @param classLoader the class loader to resolve {@value KekropConfigSource#RESOURCE_NAME},
     *                    never {@code null}
     * @param environment the environment to resolve overrides from instead of {@link System#getenv},
     *                    never {@code null}, with no {@code null} key or value (see {@link
     *                    KekropConfigSource#load(ClassLoader, String, Map)})
     * @return the loaded configuration, or {@link Optional#empty} under the identical condition
     *         {@link #tryLoad(ClassLoader)} documents, never {@code null}
     * @throws NullPointerException    if {@code classLoader} or {@code environment} is {@code null}, or
     *                                 {@code environment} holds a {@code null} key or value
     * @throws KekropDatabaseException if a present {@value #KEY_POOL_SIZE} value fails to parse as an
     *                                 integer, or a present {@value #KEY_SCHEMA_DROP_ORPHANS}/{@value
     *                                 #KEY_SCHEMA_CHANGES} value fails to parse as its target type
     * @throws org.kekrop.lifecycle.KekropLifecycleException if {@link KekropConfigSource#load(ClassLoader,
     *         String, Map)} rejects the classpath, as for {@link #tryLoad(ClassLoader)}
     */
    public static @NotNull Optional<KekropDatabaseConfig> tryLoad(
            @NotNull ClassLoader classLoader, @NotNull Map<String, String> environment) {
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(environment, "environment");
        return tryFromConfigSource(KekropConfigSource.load(classLoader, PREFIX, environment));
    }

    /**
     * Package-private test seam: builds the {@link KekropDatabaseConfig} from an already-built
     * {@link KekropConfigSource}, so the key-reading/defaulting/parsing logic is exercisable directly
     * (precedent: {@code KekropWebConfigLoader#fromSource} in {@code kekrop-web-core}).
     *
     * @throws KekropDatabaseException if a present {@value #KEY_POOL_SIZE} value fails to parse as an
     *                                 integer, or a present {@value #KEY_SCHEMA_DROP_ORPHANS}/{@value
     *                                 #KEY_SCHEMA_CHANGES} value fails to parse as its target type
     */
    static @NotNull Optional<KekropDatabaseConfig> tryFromConfigSource(
            @NotNull KekropConfigSource source) {
        Objects.requireNonNull(source, "source");
        Optional<String> url = source.get(KEY_URL);
        if (url.isEmpty()) {
            // No sensible default exists for a database URL — an absent url means this
            // source cannot supply a usable config at all, never a config built with a placeholder.
            return Optional.empty();
        }
        String user = source.get(KEY_USER).orElse(null);
        String password = source.get(KEY_PASSWORD).orElse(null);
        String dialect = source.get(KEY_DIALECT).orElse(null);
        String name = source.get(KEY_NAME, KekropDatabaseConfig.DEFAULT_NAME);
        String tableNamePrefix =
                source.get(KEY_TABLE_NAME_PREFIX, KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX);
        int poolSize = parsePoolSize(source.get(KEY_POOL_SIZE).orElse(null));
        boolean schemaDropOrphans =
                parseSchemaDropOrphans(source.get(KEY_SCHEMA_DROP_ORPHANS).orElse(null));
        SchemaChangesMode schemaChanges =
                parseSchemaChanges(source.get(KEY_SCHEMA_CHANGES).orElse(null));
        return Optional.of(
                new KekropDatabaseConfig(
                        url.get(),
                        user,
                        password,
                        dialect,
                        name,
                        tableNamePrefix,
                        poolSize,
                        schemaDropOrphans,
                        schemaChanges));
    }

    /**
     * Package-private test seam: builds the {@link KekropDatabaseConfig} from an already-populated
     * {@link Properties} instance, so the key-reading/defaulting/validation logic is exercisable
     * directly, without touching the filesystem (precedent: {@code DialectResolver}'s package-private
     * candidate-list overload).
     *
     * @throws KekropDatabaseException if {@value #KEY_URL} is missing, {@value #KEY_POOL_SIZE} is
     *                                 present but not a valid integer, {@value #KEY_SCHEMA_DROP_ORPHANS}
     *                                 is present but neither {@code "true"} nor {@code "false"}
     *                                 (case-insensitive), or {@value #KEY_SCHEMA_CHANGES} is present but
     *                                 neither {@code "strict"} nor {@code "auto"} (case-insensitive)
     */
    static @NotNull KekropDatabaseConfig fromProperties(@NotNull Properties properties) {
        Objects.requireNonNull(properties, "properties");

        String url = requiredUrl(properties);
        String user = properties.getProperty(KEY_USER);
        String password = properties.getProperty(KEY_PASSWORD);
        String dialect = properties.getProperty(KEY_DIALECT);
        String name = properties.getProperty(KEY_NAME, KekropDatabaseConfig.DEFAULT_NAME);
        String tableNamePrefix =
                properties.getProperty(
                        KEY_TABLE_NAME_PREFIX, KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX);
        int poolSize = parsePoolSize(properties.getProperty(KEY_POOL_SIZE));
        boolean schemaDropOrphans =
                parseSchemaDropOrphans(properties.getProperty(KEY_SCHEMA_DROP_ORPHANS));
        SchemaChangesMode schemaChanges =
                parseSchemaChanges(properties.getProperty(KEY_SCHEMA_CHANGES));

        return new KekropDatabaseConfig(
                url,
                user,
                password,
                dialect,
                name,
                tableNamePrefix,
                poolSize,
                schemaDropOrphans,
                schemaChanges);
    }

    private static @NotNull String requiredUrl(@NotNull Properties properties) {
        String value = properties.getProperty(KEY_URL);
        if (value == null) {
            throw new KekropDatabaseException(
                    "Database configuration is missing required key '" + KEY_URL + "'.");
        }
        return value;
    }

    private static int parsePoolSize(@Nullable String value) {
        if (value == null) {
            return KekropDatabaseConfig.DEFAULT_POOL_SIZE;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new KekropDatabaseException(
                    "Database configuration key '"
                            + KEY_POOL_SIZE
                            + "' must be an integer, got '"
                            + value
                            + "'.",
                    e);
        }
    }

    private static boolean parseSchemaDropOrphans(@Nullable String value) {
        if (value == null) {
            return KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS;
        }
        String trimmed = value.trim();
        if (trimmed.equalsIgnoreCase("true")) {
            return true;
        }
        if (trimmed.equalsIgnoreCase("false")) {
            return false;
        }
        throw new KekropDatabaseException(
                "Database configuration key '"
                        + KEY_SCHEMA_DROP_ORPHANS
                        + "' must be 'true' or 'false', got '"
                        + value
                        + "'.");
    }

    /**
     * Parses {@value #KEY_SCHEMA_CHANGES}: {@code null} (the key is
     * absent) defaults to {@link KekropDatabaseConfig#DEFAULT_SCHEMA_CHANGES} — the production default,
     * {@link SchemaChangesMode#STRICT} — mirroring {@link #parseSchemaDropOrphans}'s own null-defaults
     * shape; any other value must match {@code "strict"} or {@code "auto"}, case-insensitively, or
     * loading fails fast naming the allowed values.
     */
    private static @NotNull SchemaChangesMode parseSchemaChanges(@Nullable String value) {
        if (value == null) {
            return KekropDatabaseConfig.DEFAULT_SCHEMA_CHANGES;
        }
        String trimmed = value.trim();
        if (trimmed.equalsIgnoreCase("strict")) {
            return SchemaChangesMode.STRICT;
        }
        if (trimmed.equalsIgnoreCase("auto")) {
            return SchemaChangesMode.AUTO;
        }
        throw new KekropDatabaseException(
                "Database configuration key '"
                        + KEY_SCHEMA_CHANGES
                        + "' must be 'strict' or 'auto', got '"
                        + value
                        + "'.");
    }
}
