package org.kekrop.web.core.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.web.core.KekropWebCoreException;
import org.kekrop.web.core.proxy.TrustedProxyResolver;

/**
 * The web runtime's own configuration carrier ({@code WEB-CORE-CONFIG-1}): every
 * setting the Jetty/Jackson runtime needs to start, in one immutable value object.
 *
 * <p><b>Value carrier with a plain builder</b> — same record idiom as {@code KekropDatabaseConfig}
 * ({@code kekrop-database-core}), not the kekrop-model builder / {@code seal()} / ReadOnly AST idiom.
 * The canonical (compact) constructor only <b>validates</b>; it never fills in a default for an
 * omitted value, and it stays public because a record's canonical constructor cannot be less accessible
 * than the record. Defaults are applied by {@link KekropWebConfigLoader} when reading the shared
 * {@code kekrop.properties} config source, and by {@link #builder()}: a member the builder never set
 * takes its {@code DEFAULT_*} constant, and {@link Builder#build()} goes through the canonical
 * constructor, so every validation applies unchanged ({@code WEB-CORE-CONFIG-16}). Code that needs a
 * config outside the validation tests of this package uses the builder, so a new component does not
 * break callers.
 *
 * <p>Ranges, rejections and defaults of the members are the facts {@code WEB-CORE-CONFIG-2} to
 * {@code WEB-CORE-CONFIG-6} and {@code WEB-CORE-CONFIG-14}; the {@code DEFAULT_*} constants carry the
 * default values.
 *
 * @param port                             the TCP port the server listens on; {@code 0} lets the OS pick a
 *                                         free ephemeral port
 * @param maxUploadSizePerFileBytes        the maximum size, in bytes, of a single uploaded file
 * @param maxUploadSizePerRequestBytes     the maximum total size, in bytes, of a single request's upload
 *                                         payload
 * @param corsAllowedOrigins               the CORS-allowed origin list; {@code "*"} allows any origin and
 *                                         an empty list allows none. Never {@code null}; defensively
 *                                         copied
 * @param corsExposedHeaders               the response header names an allowed origin's script may read
 *                                         ({@code web.cors-exposed-headers}, sent as
 *                                         {@code Access-Control-Expose-Headers}); each an RFC 9110 token,
 *                                         never {@code *}; empty exposes nothing. Never {@code null};
 *                                         defensively copied
 * @param corsAllowCredentials             whether a CORS response may carry credentials (cookies,
 *                                         {@code Authorization})
 * @param corsMaxAgeSeconds                how long, in seconds, a browser may cache a CORS preflight
 *                                         response
 * @param corsAllowWildcardWithCredentials the {@code *}-with-credentials guard flag (a security default):
 *                                         unless {@code true}, {@code *} in {@link #corsAllowedOrigins()}
 *                                         combined with {@link #corsAllowCredentials()} is rejected at
 *                                         construction
 * @param secureCookiesRelaxed             a security default and a local-development escape only: when
 *                                         {@code true} a cookie this runtime issues may lose its
 *                                         {@code Secure} attribute
 * @param accessLogEnabled                 whether the access log is written at all
 * @param accessLogLevel                   how much detail the access log records; see
 *                                         {@link AccessLogLevel}. Never {@code null}
 * @param apiDocumentServedOverHttp        a security default: whether the generated API document is served
 *                                         over HTTP at all
 * @param apiDocumentTitle                 the {@code info.title} of the generated OpenAPI and AsyncAPI
 *                                         documents ({@code web.api-document-title}); never {@code null},
 *                                         blank or whitespace-only
 * @param apiDocumentVersion               the {@code info.version} of the generated OpenAPI and AsyncAPI
 *                                         documents ({@code web.api-document-version}); never
 *                                         {@code null}, blank or whitespace-only
 * @param maxBodySizeBytes                 the maximum size, in bytes, of a non-multipart request body; a
 *                                         multipart body is governed by the upload limits instead
 * @param minThreads                       Jetty's server thread-pool minimum
 * @param maxThreads                       Jetty's server thread-pool maximum
 * @param idleTimeoutSeconds               the connector's idle timeout, in seconds; it does not apply to an
 *                                         open WebSocket connection of a socket with a keep-alive
 * @param maxHeaderSizeBytes               the maximum size, in bytes, of a single request header block;
 *                                         a larger block is answered by Jetty's own {@code 431}
 * @param maxConnections                   the maximum number of concurrent connections this server
 *                                         accepts, or {@code 0} for no limit
 * @param minRequestDataRateBytesPerSecond the minimum average rate, in bytes per second, at which a request
 *                                         body must be read ({@code WEB-CORE-BODY-6}); a slower client is
 *                                         cut off, and {@code 0} disables the check
 * @param pageSizeMax                      the maximum {@code size} {@code PageQuery} accepts before the
 *                                         generated implementation answers a {@code 422}
 * @param trustedProxies                   the trusted reverse-proxy addresses/CIDRs ({@code
 *                                         WEB-CORE-PROXY-1}), IPv4 and IPv6, each a single literal address
 *                                         or a {@code /prefix} range; empty means no peer is trusted. Never
 *                                         {@code null}; defensively copied; resolved by
 *                                         {@link org.kekrop.web.core.proxy.TrustedProxyResolver}
 */
public record KekropWebConfig(
        int port,
        long maxUploadSizePerFileBytes,
        long maxUploadSizePerRequestBytes,
        @NotNull List<String> corsAllowedOrigins,
        @NotNull List<String> corsExposedHeaders,
        boolean corsAllowCredentials,
        int corsMaxAgeSeconds,
        boolean corsAllowWildcardWithCredentials,
        boolean secureCookiesRelaxed,
        boolean accessLogEnabled,
        @NotNull AccessLogLevel accessLogLevel,
        boolean apiDocumentServedOverHttp,
        @NotNull String apiDocumentTitle,
        @NotNull String apiDocumentVersion,
        long maxBodySizeBytes,
        int minThreads,
        int maxThreads,
        int idleTimeoutSeconds,
        int maxHeaderSizeBytes,
        int maxConnections,
        long minRequestDataRateBytesPerSecond,
        int pageSizeMax,
        @NotNull List<String> trustedProxies) {

    /** The CORS wildcard-origin token, per the CORS specification. */
    public static final @NotNull String WILDCARD_ORIGIN = "*";

    /** The TCP port {@link #port()} defaults to when not overridden. */
    public static final int DEFAULT_PORT = 8080;

    /**
     * The per-file upload limit {@link #maxUploadSizePerFileBytes()} defaults to when not overridden:
     * 10 MiB.
     */
    public static final long DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES = 10L * 1024 * 1024;

    /**
     * The per-request upload limit {@link #maxUploadSizePerRequestBytes()} defaults to when not
     * overridden: 50 MiB.
     */
    public static final long DEFAULT_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES = 50L * 1024 * 1024;

    /**
     * The CORS-allowed origin list {@link #corsAllowedOrigins()} defaults to when not overridden: empty
     * — no cross-origin request is allowed until explicitly configured.
     */
    public static final @NotNull List<String> DEFAULT_CORS_ALLOWED_ORIGINS = List.of();

    /**
     * The exposed-header list {@link #corsExposedHeaders()} defaults to when not overridden: empty —
     * nothing is exposed to a cross-origin script until explicitly configured.
     */
    public static final @NotNull List<String> DEFAULT_CORS_EXPOSED_HEADERS = List.of();

    /** The value {@link #corsAllowCredentials()} defaults to when not overridden: {@code false}. */
    public static final boolean DEFAULT_CORS_ALLOW_CREDENTIALS = false;

    /** The CORS preflight cache duration {@link #corsMaxAgeSeconds()} defaults to when not overridden. */
    public static final int DEFAULT_CORS_MAX_AGE_SECONDS = 3600;

    /**
     * The {@code *}-with-credentials guard {@link #corsAllowWildcardWithCredentials()} defaults to when
     * not overridden: {@code false} — the SAFE value; the unsafe combination errors at construction.
     */
    public static final boolean DEFAULT_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS = false;

    /**
     * The {@code Secure}-cookie relaxation {@link #secureCookiesRelaxed()} defaults to when not
     * overridden: {@code false} — the SAFE value; every cookie carries {@code Secure}.
     */
    public static final boolean DEFAULT_SECURE_COOKIES_RELAXED = false;

    /** The value {@link #accessLogEnabled()} defaults to when not overridden: {@code true}. */
    public static final boolean DEFAULT_ACCESS_LOG_ENABLED = true;

    /**
     * The access-log detail {@link #accessLogLevel()} defaults to when not overridden:
     * {@link AccessLogLevel#BASIC}.
     */
    public static final @NotNull AccessLogLevel DEFAULT_ACCESS_LOG_LEVEL = AccessLogLevel.BASIC;

    /**
     * Whether {@link #apiDocumentServedOverHttp()} defaults to when not overridden: {@code false} — the
     * SAFE value; serving the generated API document is an explicit opt-in.
     */
    public static final boolean DEFAULT_API_DOCUMENT_SERVED_OVER_HTTP = false;

    /**
     * The {@code info.title} {@link #apiDocumentTitle()} defaults to when not overridden: {@code "API"}.
     * Why a default at all: the OpenAPI and AsyncAPI specifications require a non-empty {@code info.title},
     * and the loader fills it when {@code web.api-document-title} is absent.
     */
    public static final @NotNull String DEFAULT_API_DOCUMENT_TITLE = "API";

    /**
     * The {@code info.version} {@link #apiDocumentVersion()} defaults to when not overridden:
     * {@code "unversioned"}. Why a default at all: the specifications require a non-empty
     * {@code info.version}, and the loader fills it when {@code web.api-document-version} is absent.
     */
    public static final @NotNull String DEFAULT_API_DOCUMENT_VERSION = "unversioned";

    /**
     * The non-multipart body-size cap {@link #maxBodySizeBytes()} defaults to when not overridden: 1 MiB.
     */
    public static final long DEFAULT_MAX_BODY_SIZE_BYTES = 1024L * 1024;

    /** The thread-pool minimum {@link #minThreads()} defaults to when not overridden: 8. */
    public static final int DEFAULT_MIN_THREADS = 8;

    /** The thread-pool maximum {@link #maxThreads()} defaults to when not overridden: 200. */
    public static final int DEFAULT_MAX_THREADS = 200;

    /**
     * The connector idle timeout {@link #idleTimeoutSeconds()} defaults to when not overridden: 30 seconds.
     */
    public static final int DEFAULT_IDLE_TIMEOUT_SECONDS = 30;

    /**
     * The request-header size cap {@link #maxHeaderSizeBytes()} defaults to when not overridden: 8 KiB.
     */
    public static final int DEFAULT_MAX_HEADER_SIZE_BYTES = 8192;

    /**
     * The connection-count cap {@link #maxConnections()} defaults to when not overridden: {@code 0} —
     * unlimited, Jetty's own default (no {@code NetworkConnectionLimit} installed).
     */
    public static final int DEFAULT_MAX_CONNECTIONS = 0;

    /**
     * The minimum request body data rate {@link #minRequestDataRateBytesPerSecond()} defaults to when not
     * overridden: 1024 bytes per second ({@code WEB-CORE-BODY-6}).
     */
    public static final long DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND = 1024L;

    /**
     * The maximum page size {@link #pageSizeMax()} defaults to when not overridden: {@code 100} — a
     * deployment with a much stronger server may raise it.
     */
    public static final int DEFAULT_PAGE_SIZE_MAX = 100;

    /**
     * The lower bound {@link #pageSizeMax()} is validated against: the default page size
     * {@code PageQuery} ({@code kekrop-web}) itself requests when a caller omits {@code size}
     * ({@code @Query(def = "25")}). A configured maximum below this value would make that very default
     * request fail its own validity check, so the compact constructor rejects it at construction rather
     * than let it surface as a confusing runtime {@code 422}.
     */
    public static final int MIN_PAGE_SIZE_MAX = 25;

    /**
     * The trusted-proxy list {@link #trustedProxies()} defaults to when not overridden: empty — no peer
     * is trusted, and the resolved client address/scheme are always the raw socket peer, unchanged.
     */
    public static final @NotNull List<String> DEFAULT_TRUSTED_PROXIES = List.of();

    /**
     * Validates every component and defensively copies the two lists; fills in no default (see the class
     * Javadoc). The first violation found is reported.
     *
     * @throws NullPointerException if {@code corsAllowedOrigins}, {@code corsExposedHeaders}, {@code accessLogLevel},
     *                              {@code trustedProxies}, {@code apiDocumentTitle} or
     *                              {@code apiDocumentVersion} is {@code null}
     * @throws KekropWebCoreException if {@code apiDocumentTitle} or {@code apiDocumentVersion} is blank
     *         (the message names the {@code web.api-document-*} key); {@code port} is outside
     *         {@code 0..65535}; an upload or body size, {@code minThreads}, {@code maxThreads},
     *         {@code idleTimeoutSeconds} or {@code maxHeaderSizeBytes} is not strictly positive;
     *         {@code maxUploadSizePerRequestBytes} is below {@code maxUploadSizePerFileBytes};
     *         {@code corsMaxAgeSeconds}, {@code maxConnections} or
     *         {@code minRequestDataRateBytesPerSecond} is negative; {@code corsAllowedOrigins}
     *         or {@code trustedProxies} holds a {@code null} or blank entry; {@code corsExposedHeaders}
     *         holds a {@code null}, blank, {@code *} or non-token entry; {@code corsAllowedOrigins}
     *         holds {@code *} together with {@code corsAllowCredentials} and without
     *         {@code corsAllowWildcardWithCredentials}; {@code minThreads} exceeds {@code maxThreads};
     *         {@code pageSizeMax} is below {@link #MIN_PAGE_SIZE_MAX}; or a {@code trustedProxies} entry
     *         is no valid IPv4/IPv6 literal or CIDR range
     */
    public KekropWebConfig {
        Objects.requireNonNull(corsAllowedOrigins, "corsAllowedOrigins");
        Objects.requireNonNull(corsExposedHeaders, "corsExposedHeaders");
        Objects.requireNonNull(accessLogLevel, "accessLogLevel");
        Objects.requireNonNull(trustedProxies, "trustedProxies");
        Objects.requireNonNull(apiDocumentTitle, "apiDocumentTitle");
        Objects.requireNonNull(apiDocumentVersion, "apiDocumentVersion");
        // A blank value is rejected rather than replaced by the default (WEB-CORE-CONFIG-14): the
        // OpenAPI/AsyncAPI specifications require a non-empty info.title/info.version, and silently
        // substituting one would hide a misconfigured key. The message names the property key.
        if (apiDocumentTitle.isBlank()) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.apiDocumentTitle (web.api-document-title) must not be blank.");
        }
        if (apiDocumentVersion.isBlank()) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.apiDocumentVersion (web.api-document-version) must not be blank.");
        }
        if (port < 0 || port > 65535) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.port must be 0 (any free port) or in range 1..65535, got "
                            + port
                            + ".");
        }
        if (maxUploadSizePerFileBytes <= 0) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.maxUploadSizePerFileBytes must be strictly positive, got "
                            + maxUploadSizePerFileBytes
                            + ".");
        }
        if (maxUploadSizePerRequestBytes <= 0) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.maxUploadSizePerRequestBytes must be strictly positive, got "
                            + maxUploadSizePerRequestBytes
                            + ".");
        }
        if (maxUploadSizePerRequestBytes < maxUploadSizePerFileBytes) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.maxUploadSizePerRequestBytes ("
                            + maxUploadSizePerRequestBytes
                            + ") must be at least maxUploadSizePerFileBytes ("
                            + maxUploadSizePerFileBytes
                            + ") - a request could otherwise never carry a single file at the per-file limit.");
        }
        if (corsMaxAgeSeconds < 0) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.corsMaxAgeSeconds must not be negative, got "
                            + corsMaxAgeSeconds
                            + ".");
        }
        for (String origin : corsAllowedOrigins) {
            if (origin == null || origin.isBlank()) {
                throw new KekropWebCoreException(
                        "KekropWebConfig.corsAllowedOrigins must not contain a null or blank entry, got "
                                + corsAllowedOrigins
                                + ".");
            }
        }
        corsAllowedOrigins = List.copyOf(corsAllowedOrigins);
        for (String header : corsExposedHeaders) {
            // '*' is a legal token character, so it is refused by name: it is a wildcard only on a
            // request without credentials, so its meaning would depend on corsAllowCredentials.
            if (header == null
                    || header.isBlank()
                    || WILDCARD_ORIGIN.equals(header)
                    || !isToken(header)) {
                throw new KekropWebCoreException(
                        "KekropWebConfig.corsExposedHeaders must contain only HTTP header field names "
                                + "(RFC 9110 tokens, never '*', blank or null), got entry '"
                                + header
                                + "' in "
                                + corsExposedHeaders
                                + ".");
            }
        }
        corsExposedHeaders = List.copyOf(corsExposedHeaders);
        if (corsAllowedOrigins.contains(WILDCARD_ORIGIN)
                && corsAllowCredentials
                && !corsAllowWildcardWithCredentials) {
            throw new KekropWebCoreException(
                    "KekropWebConfig: corsAllowedOrigins contains '"
                            + WILDCARD_ORIGIN
                            + "' together with corsAllowCredentials=true, which the CORS specification "
                            + "forbids browsers from honoring; set corsAllowWildcardWithCredentials=true "
                            + "to accept this combination explicitly, or narrow corsAllowedOrigins instead.");
        }
        if (maxBodySizeBytes <= 0) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.maxBodySizeBytes must be strictly positive, got "
                            + maxBodySizeBytes
                            + ".");
        }
        if (minThreads <= 0) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.minThreads must be strictly positive, got "
                            + minThreads
                            + ".");
        }
        if (maxThreads <= 0) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.maxThreads must be strictly positive, got "
                            + maxThreads
                            + ".");
        }
        if (minThreads > maxThreads) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.minThreads ("
                            + minThreads
                            + ") must not be greater than maxThreads ("
                            + maxThreads
                            + ").");
        }
        if (idleTimeoutSeconds <= 0) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.idleTimeoutSeconds must be strictly positive, got "
                            + idleTimeoutSeconds
                            + ".");
        }
        if (maxHeaderSizeBytes <= 0) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.maxHeaderSizeBytes must be strictly positive, got "
                            + maxHeaderSizeBytes
                            + ".");
        }
        if (maxConnections < 0) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.maxConnections must not be negative, got "
                            + maxConnections
                            + ".");
        }
        if (minRequestDataRateBytesPerSecond < 0) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.minRequestDataRateBytesPerSecond must not be negative (0 disables the check), got "
                            + minRequestDataRateBytesPerSecond
                            + ".");
        }
        if (pageSizeMax < MIN_PAGE_SIZE_MAX) {
            throw new KekropWebCoreException(
                    "KekropWebConfig.pageSizeMax must be at least "
                            + MIN_PAGE_SIZE_MAX
                            + " (PageQuery's own default page size - a lower maximum would make a request that omits"
                            + " 'size' fail its own check), got "
                            + pageSizeMax
                            + ".");
        }
        for (String proxy : trustedProxies) {
            if (proxy == null || proxy.isBlank()) {
                throw new KekropWebCoreException(
                        "KekropWebConfig.trustedProxies must not contain a null or blank entry, got "
                                + trustedProxies
                                + ".");
            }
        }
        trustedProxies = List.copyOf(trustedProxies);
        // Fails fast, naming the offending entry: the identical parsing TrustedProxyResolver itself
        // applies at request-resolution time, reused rather than duplicated (see that class's own
        // Javadoc for why this never touches DNS).
        TrustedProxyResolver.validate(trustedProxies);
    }

    /** Whether {@code value} is a non-empty RFC 9110 {@code token} (a valid HTTP field name). */
    private static boolean isToken(@NotNull String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean tchar =
                    c >= 'a' && c <= 'z'
                            || c >= 'A' && c <= 'Z'
                            || c >= '0' && c <= '9'
                            || "!#$%&'*+-.^_`|~".indexOf(c) >= 0;
            if (!tchar) {
                return false;
            }
        }
        return !value.isEmpty();
    }

    /**
     * A new builder whose every member holds its documented default ({@code WEB-CORE-CONFIG-2}); set only
     * what differs and call {@link Builder#build()} ({@code WEB-CORE-CONFIG-16}).
     *
     * @return a new builder
     */
    public static @NotNull Builder builder() {
        return new Builder();
    }

    /**
     * Builds a {@link KekropWebConfig} from the documented defaults plus the members a caller sets
     * ({@code WEB-CORE-CONFIG-16}). It validates nothing itself: {@link #build()} goes through the
     * canonical constructor, which holds every rule and rejects an invalid value with the same
     * exception as a direct call. Why: one rule set in one place, so a builder and a direct construction
     * can never disagree about what is valid.
     *
     * <p>A setter does not check its argument, apart from the three list setters, which copy their
     * argument and so reject a {@code null} list at once. A {@code null} passed to
     * {@link #accessLogLevel}, {@link #apiDocumentTitle} or {@link #apiDocumentVersion} is therefore
     * reported by {@link #build()}, not by the setter.
     *
     * <p><b>Not thread-safe</b>: confine a builder to one thread. {@link #build()} may be called more
     * than once; each call yields an independent immutable config.
     */
    public static final class Builder {
        private int port = DEFAULT_PORT;
        private long maxUploadSizePerFileBytes = DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES;
        private long maxUploadSizePerRequestBytes = DEFAULT_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES;
        private List<String> corsAllowedOrigins = DEFAULT_CORS_ALLOWED_ORIGINS;
        private List<String> corsExposedHeaders = DEFAULT_CORS_EXPOSED_HEADERS;
        private boolean corsAllowCredentials = DEFAULT_CORS_ALLOW_CREDENTIALS;
        private int corsMaxAgeSeconds = DEFAULT_CORS_MAX_AGE_SECONDS;
        private boolean corsAllowWildcardWithCredentials =
                DEFAULT_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS;
        private boolean secureCookiesRelaxed = DEFAULT_SECURE_COOKIES_RELAXED;
        private boolean accessLogEnabled = DEFAULT_ACCESS_LOG_ENABLED;
        private AccessLogLevel accessLogLevel = DEFAULT_ACCESS_LOG_LEVEL;
        private boolean apiDocumentServedOverHttp = DEFAULT_API_DOCUMENT_SERVED_OVER_HTTP;
        private String apiDocumentTitle = DEFAULT_API_DOCUMENT_TITLE;
        private String apiDocumentVersion = DEFAULT_API_DOCUMENT_VERSION;
        private long maxBodySizeBytes = DEFAULT_MAX_BODY_SIZE_BYTES;
        private int minThreads = DEFAULT_MIN_THREADS;
        private int maxThreads = DEFAULT_MAX_THREADS;
        private int idleTimeoutSeconds = DEFAULT_IDLE_TIMEOUT_SECONDS;
        private int maxHeaderSizeBytes = DEFAULT_MAX_HEADER_SIZE_BYTES;
        private int maxConnections = DEFAULT_MAX_CONNECTIONS;
        private long minRequestDataRateBytesPerSecond =
                DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND;
        private int pageSizeMax = DEFAULT_PAGE_SIZE_MAX;
        private List<String> trustedProxies = DEFAULT_TRUSTED_PROXIES;

        private Builder() {}

        /**
         * Sets {@link KekropWebConfig#port()}.
         *
         * @param port the value
         * @return this builder
         */
        public @NotNull Builder port(int port) {
            this.port = port;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#maxUploadSizePerFileBytes()}.
         *
         * @param maxUploadSizePerFileBytes the value
         * @return this builder
         */
        public @NotNull Builder maxUploadSizePerFileBytes(long maxUploadSizePerFileBytes) {
            this.maxUploadSizePerFileBytes = maxUploadSizePerFileBytes;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#maxUploadSizePerRequestBytes()}.
         *
         * @param maxUploadSizePerRequestBytes the value
         * @return this builder
         */
        public @NotNull Builder maxUploadSizePerRequestBytes(long maxUploadSizePerRequestBytes) {
            this.maxUploadSizePerRequestBytes = maxUploadSizePerRequestBytes;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#corsAllowedOrigins()}; the list is copied now, so a later change to the argument
         * does not reach this builder ({@code WEB-CORE-CONFIG-7}).
         *
         * @param corsAllowedOrigins the value
         * @return this builder
         * @throws NullPointerException if the list is {@code null}; a {@code null} or blank entry is rejected by
         *                              {@link #build()}
         */
        public @NotNull Builder corsAllowedOrigins(@NotNull List<String> corsAllowedOrigins) {
            this.corsAllowedOrigins = new ArrayList<>(corsAllowedOrigins);
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#corsExposedHeaders()}; the list is copied now, so a later change to the argument
         * does not reach this builder ({@code WEB-CORE-CONFIG-7}).
         *
         * @param corsExposedHeaders the value
         * @return this builder
         * @throws NullPointerException if the list is {@code null}; an invalid entry is rejected by {@link #build()}
         */
        public @NotNull Builder corsExposedHeaders(@NotNull List<String> corsExposedHeaders) {
            this.corsExposedHeaders = new ArrayList<>(corsExposedHeaders);
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#corsAllowCredentials()}.
         *
         * @param corsAllowCredentials the value
         * @return this builder
         */
        public @NotNull Builder corsAllowCredentials(boolean corsAllowCredentials) {
            this.corsAllowCredentials = corsAllowCredentials;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#corsMaxAgeSeconds()}.
         *
         * @param corsMaxAgeSeconds the value
         * @return this builder
         */
        public @NotNull Builder corsMaxAgeSeconds(int corsMaxAgeSeconds) {
            this.corsMaxAgeSeconds = corsMaxAgeSeconds;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#corsAllowWildcardWithCredentials()}.
         *
         * @param corsAllowWildcardWithCredentials the value
         * @return this builder
         */
        public @NotNull Builder corsAllowWildcardWithCredentials(
                boolean corsAllowWildcardWithCredentials) {
            this.corsAllowWildcardWithCredentials = corsAllowWildcardWithCredentials;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#secureCookiesRelaxed()}.
         *
         * @param secureCookiesRelaxed the value
         * @return this builder
         */
        public @NotNull Builder secureCookiesRelaxed(boolean secureCookiesRelaxed) {
            this.secureCookiesRelaxed = secureCookiesRelaxed;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#accessLogEnabled()}.
         *
         * @param accessLogEnabled the value
         * @return this builder
         */
        public @NotNull Builder accessLogEnabled(boolean accessLogEnabled) {
            this.accessLogEnabled = accessLogEnabled;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#accessLogLevel()}.
         *
         * @param accessLogLevel the value
         * @return this builder
         */
        public @NotNull Builder accessLogLevel(@NotNull AccessLogLevel accessLogLevel) {
            this.accessLogLevel = accessLogLevel;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#apiDocumentServedOverHttp()}.
         *
         * @param apiDocumentServedOverHttp the value
         * @return this builder
         */
        public @NotNull Builder apiDocumentServedOverHttp(boolean apiDocumentServedOverHttp) {
            this.apiDocumentServedOverHttp = apiDocumentServedOverHttp;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#apiDocumentTitle()}.
         *
         * @param apiDocumentTitle the value
         * @return this builder
         */
        public @NotNull Builder apiDocumentTitle(@NotNull String apiDocumentTitle) {
            this.apiDocumentTitle = apiDocumentTitle;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#apiDocumentVersion()}.
         *
         * @param apiDocumentVersion the value
         * @return this builder
         */
        public @NotNull Builder apiDocumentVersion(@NotNull String apiDocumentVersion) {
            this.apiDocumentVersion = apiDocumentVersion;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#maxBodySizeBytes()}.
         *
         * @param maxBodySizeBytes the value
         * @return this builder
         */
        public @NotNull Builder maxBodySizeBytes(long maxBodySizeBytes) {
            this.maxBodySizeBytes = maxBodySizeBytes;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#minThreads()}.
         *
         * @param minThreads the value
         * @return this builder
         */
        public @NotNull Builder minThreads(int minThreads) {
            this.minThreads = minThreads;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#maxThreads()}.
         *
         * @param maxThreads the value
         * @return this builder
         */
        public @NotNull Builder maxThreads(int maxThreads) {
            this.maxThreads = maxThreads;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#idleTimeoutSeconds()}.
         *
         * @param idleTimeoutSeconds the value
         * @return this builder
         */
        public @NotNull Builder idleTimeoutSeconds(int idleTimeoutSeconds) {
            this.idleTimeoutSeconds = idleTimeoutSeconds;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#maxHeaderSizeBytes()}.
         *
         * @param maxHeaderSizeBytes the value
         * @return this builder
         */
        public @NotNull Builder maxHeaderSizeBytes(int maxHeaderSizeBytes) {
            this.maxHeaderSizeBytes = maxHeaderSizeBytes;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#maxConnections()}.
         *
         * @param maxConnections the value
         * @return this builder
         */
        public @NotNull Builder maxConnections(int maxConnections) {
            this.maxConnections = maxConnections;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#minRequestDataRateBytesPerSecond()}.
         *
         * @param minRequestDataRateBytesPerSecond the value
         * @return this builder
         */
        public @NotNull Builder minRequestDataRateBytesPerSecond(
                long minRequestDataRateBytesPerSecond) {
            this.minRequestDataRateBytesPerSecond = minRequestDataRateBytesPerSecond;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#pageSizeMax()}.
         *
         * @param pageSizeMax the value
         * @return this builder
         */
        public @NotNull Builder pageSizeMax(int pageSizeMax) {
            this.pageSizeMax = pageSizeMax;
            return this;
        }

        /**
         * Sets {@link KekropWebConfig#trustedProxies()}; the list is copied now, so a later change to the argument
         * does not reach this builder ({@code WEB-CORE-CONFIG-7}).
         *
         * @param trustedProxies the value
         * @return this builder
         * @throws NullPointerException if the list is {@code null}; a {@code null}, blank or malformed entry is
         *                              rejected by {@link #build()}
         */
        public @NotNull Builder trustedProxies(@NotNull List<String> trustedProxies) {
            this.trustedProxies = new ArrayList<>(trustedProxies);
            return this;
        }

        /**
         * Constructs the config through the canonical constructor; every rule of that constructor applies.
         *
         * @return a new, immutable config
         * @throws NullPointerException   if {@code accessLogLevel}, {@code apiDocumentTitle} or
         *                                {@code apiDocumentVersion} was set to {@code null}
         * @throws KekropWebCoreException if a member violates the constructor's rules (the constructor's
         *                                Javadoc lists them)
         */
        public @NotNull KekropWebConfig build() {
            return new KekropWebConfig(
                    port,
                    maxUploadSizePerFileBytes,
                    maxUploadSizePerRequestBytes,
                    corsAllowedOrigins,
                    corsExposedHeaders,
                    corsAllowCredentials,
                    corsMaxAgeSeconds,
                    corsAllowWildcardWithCredentials,
                    secureCookiesRelaxed,
                    accessLogEnabled,
                    accessLogLevel,
                    apiDocumentServedOverHttp,
                    apiDocumentTitle,
                    apiDocumentVersion,
                    maxBodySizeBytes,
                    minThreads,
                    maxThreads,
                    idleTimeoutSeconds,
                    maxHeaderSizeBytes,
                    maxConnections,
                    minRequestDataRateBytesPerSecond,
                    pageSizeMax,
                    trustedProxies);
        }
    }

    /** How much detail {@link KekropWebConfig#accessLogLevel()} records for each access-log entry. */
    public enum AccessLogLevel {
        /** Method, path, status code, duration and the resolved client address. */
        BASIC,
        /** Everything {@link #BASIC} records, plus the request's {@code Referer} and {@code User-Agent} when present. */
        DETAILED
    }
}
