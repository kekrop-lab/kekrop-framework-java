package org.kekrop.web.core.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropConfigSource;
import org.kekrop.web.core.KekropWebCoreException;

/**
 * Loads a {@link KekropWebConfig} from the shared, application-wide config source ({@code
 * KekropConfigSource}, {@code kekrop-lifecycle}) — never a standalone {@code Properties} read of
 * its own. Precedence, resolved entirely by {@link KekropConfigSource} at the
 * {@value #PREFIX} prefix, is fixed: environment variable &rarr; {@code kekrop.properties} file &rarr;
 * this class's own {@code KekropWebConfig.DEFAULT_*} fallback. {@code web.port} maps to the environment
 * variable {@code WEB_PORT} by {@link KekropConfigSource}'s own dot-to-underscore, upper-cased name
 * mapping, so no separate mapping table is needed here.
 *
 * <p><b>Recognized keys</b> (each under the {@value #PREFIX} prefix, e.g. {@code web.port}); every key
 * is optional:
 * <ul>
 *   <li>integers: {@value #KEY_PORT}, {@value #KEY_CORS_MAX_AGE_SECONDS}, {@value #KEY_MIN_THREADS},
 *       {@value #KEY_MAX_THREADS}, {@value #KEY_IDLE_TIMEOUT_SECONDS}, {@value #KEY_MAX_HEADER_SIZE_BYTES},
 *       {@value #KEY_MAX_CONNECTIONS} (the configurable Jetty limits) and {@value #KEY_PAGE_SIZE_MAX}
 *       (the {@code PageQuery} page-size maximum);</li>
 *   <li>integers that may exceed the {@code int} range: {@value #KEY_MAX_UPLOAD_SIZE_PER_FILE_BYTES},
 *       {@value #KEY_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES} and {@value #KEY_MAX_BODY_SIZE_BYTES} (bytes),
 *       and {@value #KEY_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND} (bytes per second; {@code 0}
 *       disables the check);</li>
 *   <li>booleans, exactly {@code "true"} or {@code "false"}, case-insensitive:
 *       {@value #KEY_CORS_ALLOW_CREDENTIALS}, {@value #KEY_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS},
 *       {@value #KEY_SECURE_COOKIES_RELAXED}, {@value #KEY_ACCESS_LOG_ENABLED} and
 *       {@value #KEY_API_DOCUMENT_HTTP_ENABLED};</li>
 *   <li>comma-separated lists, each item trimmed and an empty item dropped:
 *       {@value #KEY_CORS_ALLOWED_ORIGINS} (origins), {@value #KEY_CORS_EXPOSED_HEADERS} (response
 *       header names) and {@value #KEY_TRUSTED_PROXIES} (IPv4/IPv6 addresses or CIDR ranges);</li>
 *   <li>{@value #KEY_ACCESS_LOG_LEVEL}: one of {@link KekropWebConfig.AccessLogLevel}'s names,
 *       case-insensitive;</li>
 *   <li>strings: {@value #KEY_API_DOCUMENT_TITLE} and {@value #KEY_API_DOCUMENT_VERSION}, the
 *       {@code info} of the generated documents; a blank value is rejected by
 *       {@link KekropWebConfig}.</li>
 * </ul>
 * Why the loader checks so little: every value is trusted structurally only here, parsed into its target
 * type and nothing more; the {@link KekropWebConfig} compact constructor is the one place that enforces
 * the actual invariants (e.g. a valid port range, a positive upload limit, the {@code *}-with-credentials
 * guard, {@code minThreads <= maxThreads}), so a loaded and a hand-built config obey the same rules.
 *
 * <p><b>The one startup-log line this call produces is {@link KekropConfigSource#load}'s own</b> —
 * this class calls {@code KekropConfigSource.load(classLoader, prefix)}, which already logs
 * whether {@code kekrop.properties} was found and how many of this prefix's own values the environment
 * overrode; this loader deliberately emits no second line of its own.
 *
 * <p>Not instantiable — every member is static.
 */
public final class KekropWebConfigLoader {

    /** This module's own {@link KekropConfigSource} prefix (the shared config source's per-module prefix). */
    public static final @NotNull String PREFIX = "web";

    static final String KEY_PORT = "port";
    static final String KEY_MAX_UPLOAD_SIZE_PER_FILE_BYTES = "max-upload-size-per-file-bytes";
    static final String KEY_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES = "max-upload-size-per-request-bytes";
    static final String KEY_CORS_ALLOWED_ORIGINS = "cors-allowed-origins";
    static final String KEY_CORS_EXPOSED_HEADERS = "cors-exposed-headers";
    static final String KEY_CORS_ALLOW_CREDENTIALS = "cors-allow-credentials";
    static final String KEY_CORS_MAX_AGE_SECONDS = "cors-max-age-seconds";
    static final String KEY_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS =
            "cors-allow-wildcard-with-credentials";
    static final String KEY_SECURE_COOKIES_RELAXED = "secure-cookies-relaxed";
    static final String KEY_ACCESS_LOG_ENABLED = "access-log-enabled";
    static final String KEY_ACCESS_LOG_LEVEL = "access-log-level";
    static final String KEY_API_DOCUMENT_HTTP_ENABLED = "api-document-http-enabled";
    static final String KEY_API_DOCUMENT_TITLE = "api-document-title";
    static final String KEY_API_DOCUMENT_VERSION = "api-document-version";
    static final String KEY_MAX_BODY_SIZE_BYTES = "max-body-size-bytes";
    static final String KEY_MIN_THREADS = "min-threads";
    static final String KEY_MAX_THREADS = "max-threads";
    static final String KEY_IDLE_TIMEOUT_SECONDS = "idle-timeout-seconds";
    static final String KEY_MAX_HEADER_SIZE_BYTES = "max-header-size-bytes";
    static final String KEY_MAX_CONNECTIONS = "max-connections";
    static final String KEY_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND =
            "min-request-data-rate-bytes-per-second";
    static final String KEY_PAGE_SIZE_MAX = "page-size-max";
    static final String KEY_TRUSTED_PROXIES = "trusted-proxies";

    private KekropWebConfigLoader() {}

    /**
     * Loads {@value KekropConfigSource#RESOURCE_NAME} from {@code classLoader}'s classpath (through the
     * shared {@link KekropConfigSource}, prefix {@value #PREFIX}) and builds the resulting
     * {@link KekropWebConfig}.
     *
     * @param classLoader the class loader to resolve {@value KekropConfigSource#RESOURCE_NAME} from,
     *                    never {@code null}
     * @return the loaded configuration, never {@code null}
     * @throws KekropWebCoreException if a present value fails to parse as its target type, or fails
     *                            {@link KekropWebConfig}'s own construction-time validation
     * @throws org.kekrop.lifecycle.KekropLifecycleException if the shared config source refuses the
     *                            classpath (see {@link KekropConfigSource#load(ClassLoader, String)})
     * @throws NullPointerException if {@code classLoader} is {@code null}
     */
    public static @NotNull KekropWebConfig load(@NotNull ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        return fromSource(KekropConfigSource.load(classLoader, PREFIX));
    }

    /**
     * A supported entry point for a caller that must supply the environment explicitly, rather than
     * resolving overrides against the real, process-wide {@link System#getenv()} — the affordance
     * {@link KekropConfigSource}'s own three-argument
     * {@code load(ClassLoader, String, Map)} overload exists for, since
     * the real environment cannot be substituted any other way. Otherwise identical to
     * {@link #load(ClassLoader)}.
     *
     * <p><b>Every caller in this codebase is a test-support seam</b> (mirroring the identical need in
     * {@code kekrop-database-core}): {@code KekropWebConfigLoaderTest} calls this overload directly, and
     * {@code KekropWebModule}'s package-private {@code resolveConfig(registry, classLoader, environment)}
     * test overload delegates to it. <b>{@code KekropWebModule#init} itself never calls this
     * overload</b> — it resolves through {@link #load(ClassLoader)}, so the startup-resolution log line
     * fires exactly once, from that one real call. The overload exists so a test is deterministic
     * regardless of what the machine running the build exports.
     *
     * <p>It is public, not package-private, because {@code KekropWebModule} (in the parent package
     * {@code org.kekrop.web.core}) needs to reach it — the same structural reason
     * {@code KekropDatabaseConfigLoader#tryLoad(ClassLoader, Map)} is public.
     *
     * @param classLoader the class loader to resolve {@value KekropConfigSource#RESOURCE_NAME} from,
     *                    never {@code null}
     * @param environment the environment to resolve overrides from instead of {@link System#getenv()},
     *                    never {@code null} and never containing a {@code null} key or a {@code null}
     *                    value (both rejected — see {@link KekropConfigSource#load(ClassLoader, String,
     *                    Map)} for why)
     * @return the loaded configuration, never {@code null}
     * @throws KekropWebCoreException if a present value fails to parse as its target type, or fails
     *                            {@link KekropWebConfig}'s own construction-time validation
     * @throws org.kekrop.lifecycle.KekropLifecycleException if the shared config source refuses the
     *                            classpath (see {@link KekropConfigSource#load(ClassLoader, String, Map)})
     * @throws NullPointerException if {@code classLoader} or {@code environment} is {@code null}, or
     *                            {@code environment} holds a {@code null} key or value
     */
    public static @NotNull KekropWebConfig load(
            @NotNull ClassLoader classLoader, @NotNull Map<String, String> environment) {
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(environment, "environment");
        return fromSource(KekropConfigSource.load(classLoader, PREFIX, environment));
    }

    /**
     * Package-private test seam: builds the {@link KekropWebConfig} from an already-built
     * {@link KekropConfigSource}, so the key-reading/defaulting/parsing logic is exercisable directly
     * (precedent: {@code KekropDatabaseConfigLoader#fromProperties} in {@code kekrop-database-core}).
     *
     * @param source the already-built config source, never {@code null}
     * @return the loaded configuration, never {@code null}
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws KekropWebCoreException if a present value fails to parse as its target type, or fails
     *                            {@link KekropWebConfig}'s own construction-time validation
     */
    static @NotNull KekropWebConfig fromSource(@NotNull KekropConfigSource source) {
        Objects.requireNonNull(source, "source");

        int port = parseInt(source, KEY_PORT, KekropWebConfig.DEFAULT_PORT);
        long maxUploadSizePerFileBytes =
                parseLong(
                        source,
                        KEY_MAX_UPLOAD_SIZE_PER_FILE_BYTES,
                        KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES);
        long maxUploadSizePerRequestBytes =
                parseLong(
                        source,
                        KEY_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES,
                        KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES);
        List<String> corsAllowedOrigins =
                parseCommaList(
                        source,
                        KEY_CORS_ALLOWED_ORIGINS,
                        KekropWebConfig.DEFAULT_CORS_ALLOWED_ORIGINS);
        boolean corsAllowCredentials =
                parseBoolean(
                        source,
                        KEY_CORS_ALLOW_CREDENTIALS,
                        KekropWebConfig.DEFAULT_CORS_ALLOW_CREDENTIALS);
        int corsMaxAgeSeconds =
                parseInt(
                        source,
                        KEY_CORS_MAX_AGE_SECONDS,
                        KekropWebConfig.DEFAULT_CORS_MAX_AGE_SECONDS);
        boolean corsAllowWildcardWithCredentials =
                parseBoolean(
                        source,
                        KEY_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS,
                        KekropWebConfig.DEFAULT_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS);
        boolean secureCookiesRelaxed =
                parseBoolean(
                        source,
                        KEY_SECURE_COOKIES_RELAXED,
                        KekropWebConfig.DEFAULT_SECURE_COOKIES_RELAXED);
        boolean accessLogEnabled =
                parseBoolean(
                        source, KEY_ACCESS_LOG_ENABLED, KekropWebConfig.DEFAULT_ACCESS_LOG_ENABLED);
        KekropWebConfig.AccessLogLevel accessLogLevel = parseAccessLogLevel(source);
        boolean apiDocumentServedOverHttp =
                parseBoolean(
                        source,
                        KEY_API_DOCUMENT_HTTP_ENABLED,
                        KekropWebConfig.DEFAULT_API_DOCUMENT_SERVED_OVER_HTTP);
        // Absent -> default; a present-but-blank value reaches the constructor unchanged and is
        // rejected there, naming the key (WEB-CORE-CONFIG-14).
        String apiDocumentTitle =
                source.get(KEY_API_DOCUMENT_TITLE)
                        .orElse(KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE);
        String apiDocumentVersion =
                source.get(KEY_API_DOCUMENT_VERSION)
                        .orElse(KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);
        long maxBodySizeBytes =
                parseLong(
                        source,
                        KEY_MAX_BODY_SIZE_BYTES,
                        KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES);
        int minThreads = parseInt(source, KEY_MIN_THREADS, KekropWebConfig.DEFAULT_MIN_THREADS);
        int maxThreads = parseInt(source, KEY_MAX_THREADS, KekropWebConfig.DEFAULT_MAX_THREADS);
        int idleTimeoutSeconds =
                parseInt(
                        source,
                        KEY_IDLE_TIMEOUT_SECONDS,
                        KekropWebConfig.DEFAULT_IDLE_TIMEOUT_SECONDS);
        int maxHeaderSizeBytes =
                parseInt(
                        source,
                        KEY_MAX_HEADER_SIZE_BYTES,
                        KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES);
        int maxConnections =
                parseInt(source, KEY_MAX_CONNECTIONS, KekropWebConfig.DEFAULT_MAX_CONNECTIONS);
        long minRequestDataRateBytesPerSecond =
                parseLong(
                        source,
                        KEY_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND,
                        KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND);
        int pageSizeMax =
                parseInt(source, KEY_PAGE_SIZE_MAX, KekropWebConfig.DEFAULT_PAGE_SIZE_MAX);
        List<String> trustedProxies =
                parseCommaList(
                        source, KEY_TRUSTED_PROXIES, KekropWebConfig.DEFAULT_TRUSTED_PROXIES);
        List<String> corsExposedHeaders =
                parseCommaList(
                        source,
                        KEY_CORS_EXPOSED_HEADERS,
                        KekropWebConfig.DEFAULT_CORS_EXPOSED_HEADERS);

        // Every member is read above (each key applies its own default), so every setter is called;
        // validation stays in the canonical constructor reached through build().
        return KekropWebConfig.builder()
                .port(port)
                .maxUploadSizePerFileBytes(maxUploadSizePerFileBytes)
                .maxUploadSizePerRequestBytes(maxUploadSizePerRequestBytes)
                .corsAllowedOrigins(corsAllowedOrigins)
                .corsExposedHeaders(corsExposedHeaders)
                .corsAllowCredentials(corsAllowCredentials)
                .corsMaxAgeSeconds(corsMaxAgeSeconds)
                .corsAllowWildcardWithCredentials(corsAllowWildcardWithCredentials)
                .secureCookiesRelaxed(secureCookiesRelaxed)
                .accessLogEnabled(accessLogEnabled)
                .accessLogLevel(accessLogLevel)
                .apiDocumentServedOverHttp(apiDocumentServedOverHttp)
                .apiDocumentTitle(apiDocumentTitle)
                .apiDocumentVersion(apiDocumentVersion)
                .maxBodySizeBytes(maxBodySizeBytes)
                .minThreads(minThreads)
                .maxThreads(maxThreads)
                .idleTimeoutSeconds(idleTimeoutSeconds)
                .maxHeaderSizeBytes(maxHeaderSizeBytes)
                .maxConnections(maxConnections)
                .minRequestDataRateBytesPerSecond(minRequestDataRateBytesPerSecond)
                .pageSizeMax(pageSizeMax)
                .trustedProxies(trustedProxies)
                .build();
    }

    private static int parseInt(
            @NotNull KekropConfigSource source, @NotNull String key, int defaultValue) {
        String value = source.get(key).orElse(null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new KekropWebCoreException(
                    "Web configuration key '" + key + "' must be an integer, got '" + value + "'.",
                    e);
        }
    }

    private static long parseLong(
            @NotNull KekropConfigSource source, @NotNull String key, long defaultValue) {
        String value = source.get(key).orElse(null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new KekropWebCoreException(
                    "Web configuration key '" + key + "' must be an integer, got '" + value + "'.",
                    e);
        }
    }

    private static boolean parseBoolean(
            @NotNull KekropConfigSource source, @NotNull String key, boolean defaultValue) {
        String value = source.get(key).orElse(null);
        if (value == null) {
            return defaultValue;
        }
        String trimmed = value.trim();
        if (trimmed.equalsIgnoreCase("true")) {
            return true;
        }
        if (trimmed.equalsIgnoreCase("false")) {
            return false;
        }
        throw new KekropWebCoreException(
                "Web configuration key '"
                        + key
                        + "' must be 'true' or 'false', got '"
                        + value
                        + "'.");
    }

    /** Splits a comma-separated key on commas, trims each token and drops the empty ones. */
    private static @NotNull List<String> parseCommaList(
            @NotNull KekropConfigSource source,
            @NotNull String key,
            @NotNull List<String> defaultValue) {
        String value = source.get(key).orElse(null);
        if (value == null) {
            return defaultValue;
        }
        List<String> items = new ArrayList<>();
        for (String item : value.split(",")) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty()) {
                items.add(trimmed);
            }
        }
        return items;
    }

    private static @NotNull KekropWebConfig.AccessLogLevel parseAccessLogLevel(
            @NotNull KekropConfigSource source) {
        String value = source.get(KEY_ACCESS_LOG_LEVEL).orElse(null);
        if (value == null) {
            return KekropWebConfig.DEFAULT_ACCESS_LOG_LEVEL;
        }
        String trimmed = value.trim().toUpperCase(Locale.ROOT);
        for (KekropWebConfig.AccessLogLevel level : KekropWebConfig.AccessLogLevel.values()) {
            if (level.name().equals(trimmed)) {
                return level;
            }
        }
        throw new KekropWebCoreException(
                "Web configuration key '"
                        + KEY_ACCESS_LOG_LEVEL
                        + "' must be one of "
                        + Arrays.toString(KekropWebConfig.AccessLogLevel.values())
                        + ", got '"
                        + value
                        + "'.");
    }
}
