package org.kekrop.web.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropConfigSource;
import org.kekrop.web.core.KekropWebCoreException;

/**
 * Oracle for {@link KekropWebConfigLoader}: it must resolve every {@link KekropWebConfig} value through
 * the shared {@link KekropConfigSource} at the {@value KekropWebConfigLoader#PREFIX} prefix —
 * never a standalone {@code Properties} read of its own — and let {@link KekropWebConfig}'s own compact
 * constructor enforce value-level validation.
 * <p>
 * {@link KekropConfigSource}'s own precedence (environment variable &rarr; file &rarr; default) is
 * already exercised end-to-end in {@code kekrop-lifecycle}'s own {@code KekropConfigSourceTest}; this
 * class does not re-prove that precedence, only that this loader reads the right keys and parses them
 * correctly. A hand-built {@link ClassLoader} serving a synthetic in-memory {@code kekrop.properties}
 * stream (mirrors {@code KekropConfigSourceTest}'s own {@code FixedResourcesClassLoader} technique)
 * lets every scenario below run with no real filesystem resource and no process-environment mocking.
 * <p>
 * Every case below also passes an explicit environment map (mirroring the identical
 * seam in {@code kekrop-database-core}) through {@link KekropWebConfigLoader}'s package-private
 * {@code load(ClassLoader, Map)} test seam. The synthetic class loader above neutralizes only the
 * classpath-file half of {@link KekropConfigSource}'s two sources; without an explicit environment too,
 * a real {@code WEB_PORT} (or any other {@code WEB_*}) variable on the machine running the build could
 * silently perturb, or silently confirm for the wrong reason, every assertion below. An empty map
 * ({@link Map#of()}) reproduces "no override present" deterministically; a non-empty one exercises the
 * environment-over-file precedence itself (below).
 *
 * <p>Pins {@code WEB-CORE-CONFIG-9}, {@code WEB-CORE-CONFIG-10}, {@code WEB-CORE-CONFIG-14}, {@code WEB-CORE-CONFIG-15}, {@code WEB-CORE-CONFIG-18},
 * {@code WEB-CORE-BODY-6}.
 */
class KekropWebConfigLoaderTest {

    /**
     * Overrides both {@code getResourceAsStream} and {@code getResources},
     * consistently. {@code KekropConfigSource#load} now reads the classpath exclusively through
     * {@code ClassLoader#getResources} (to enforce its own one-file rule); a double overriding only
     * {@code getResourceAsStream} would silently look empty to it. {@code getResourceAsStream} is kept
     * serving the identical bytes regardless, so this double never disagrees with itself about what it
     * serves, whichever of the two methods a caller happens to use.
     */
    private static @NotNull ClassLoader classLoaderServing(@NotNull Properties properties) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            properties.store(bytes, null);
        } catch (IOException e) {
            throw new AssertionError("Failed to serialize test-fixture properties.", e);
        }
        byte[] content = bytes.toByteArray();
        return new ClassLoader(null) {
            @Override
            public InputStream getResourceAsStream(String name) {
                if (KekropConfigSource.RESOURCE_NAME.equals(name)) {
                    return new ByteArrayInputStream(content);
                }
                return null;
            }

            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                if (KekropConfigSource.RESOURCE_NAME.equals(name)) {
                    return Collections.enumeration(List.of(fakeResourceUrl(content)));
                }
                return Collections.emptyEnumeration();
            }
        };
    }

    /**
     * Builds a {@code URL} backed by a hand-supplied {@link URLStreamHandler} so its content is served
     * straight from {@code content}, with no real file on disk — {@link URL#of(URI, URLStreamHandler)}
     * bypasses the JVM-wide handler-factory lookup entirely (same technique as
     * {@code KekropConfigSourceTest}'s own fake-resource helper in {@code kekrop-lifecycle}).
     */
    @NotNull
    private static URL fakeResourceUrl(byte @NotNull [] content) throws MalformedURLException {
        return URL.of(
                URI.create("test:/kekrop-web-core/" + KekropConfigSource.RESOURCE_NAME),
                new URLStreamHandler() {
                    @Override
                    protected URLConnection openConnection(URL url) {
                        return new URLConnection(url) {
                            @Override
                            public void connect() {
                                // No real connection to establish - content is served directly
                                // below.
                            }

                            @Override
                            public InputStream getInputStream() {
                                return new ByteArrayInputStream(content);
                            }
                        };
                    }
                });
    }

    private static @NotNull KekropWebConfig loadFrom(@NotNull Properties properties) {
        // Explicit empty environment: without it, a real WEB_* variable on the machine
        // running the build could silently override the file value a scenario is asserting on.
        return KekropWebConfigLoader.load(classLoaderServing(properties), Map.of());
    }

    private static @NotNull Properties propertiesOf(@NotNull String key, @NotNull String value) {
        Properties properties = new Properties();
        properties.setProperty(key, value);
        return properties;
    }

    @Test
    void loadsEveryDefaultWhenNoPropertiesFileIsOnTheClasspath() throws Exception {
        try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
            // Explicit empty environment: without it, a real WEB_* variable on the machine
            // running the build could apply a value instead of the framework default this asserts
            // on.
            KekropWebConfig config = KekropWebConfigLoader.load(empty, Map.of());

            assertThat(config.port()).isEqualTo(KekropWebConfig.DEFAULT_PORT);
            assertThat(config.maxUploadSizePerFileBytes())
                    .isEqualTo(KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES);
            assertThat(config.maxUploadSizePerRequestBytes())
                    .isEqualTo(KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES);
            assertThat(config.corsAllowedOrigins())
                    .isEqualTo(KekropWebConfig.DEFAULT_CORS_ALLOWED_ORIGINS);
            assertThat(config.corsAllowCredentials())
                    .isEqualTo(KekropWebConfig.DEFAULT_CORS_ALLOW_CREDENTIALS);
            assertThat(config.corsMaxAgeSeconds())
                    .isEqualTo(KekropWebConfig.DEFAULT_CORS_MAX_AGE_SECONDS);
            assertThat(config.corsAllowWildcardWithCredentials())
                    .isEqualTo(KekropWebConfig.DEFAULT_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS);
            assertThat(config.secureCookiesRelaxed())
                    .isEqualTo(KekropWebConfig.DEFAULT_SECURE_COOKIES_RELAXED);
            assertThat(config.accessLogEnabled())
                    .isEqualTo(KekropWebConfig.DEFAULT_ACCESS_LOG_ENABLED);
            assertThat(config.accessLogLevel()).isEqualTo(KekropWebConfig.DEFAULT_ACCESS_LOG_LEVEL);
            assertThat(config.apiDocumentServedOverHttp())
                    .isEqualTo(KekropWebConfig.DEFAULT_API_DOCUMENT_SERVED_OVER_HTTP);
            assertThat(config.apiDocumentTitle())
                    .isEqualTo(KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE);
            assertThat(config.apiDocumentVersion())
                    .isEqualTo(KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);
            assertThat(config.maxBodySizeBytes())
                    .isEqualTo(KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES);
            assertThat(config.minThreads()).isEqualTo(KekropWebConfig.DEFAULT_MIN_THREADS);
            assertThat(config.maxThreads()).isEqualTo(KekropWebConfig.DEFAULT_MAX_THREADS);
            assertThat(config.idleTimeoutSeconds())
                    .isEqualTo(KekropWebConfig.DEFAULT_IDLE_TIMEOUT_SECONDS);
            assertThat(config.maxHeaderSizeBytes())
                    .isEqualTo(KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES);
            assertThat(config.maxConnections()).isEqualTo(KekropWebConfig.DEFAULT_MAX_CONNECTIONS);
            assertThat(config.minRequestDataRateBytesPerSecond())
                    .isEqualTo(KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND);
            assertThat(config.pageSizeMax()).isEqualTo(KekropWebConfig.DEFAULT_PAGE_SIZE_MAX);
            assertThat(config.trustedProxies()).isEqualTo(KekropWebConfig.DEFAULT_TRUSTED_PROXIES);
        }
    }

    @Test
    void loadsEveryValueFromThePropertiesFile() {
        Properties properties = new Properties();
        properties.setProperty("web.port", "9090");
        properties.setProperty("web.max-upload-size-per-file-bytes", "1000");
        properties.setProperty("web.max-upload-size-per-request-bytes", "5000");
        properties.setProperty(
                "web.cors-allowed-origins", " https://a.example , https://b.example ,, ");
        properties.setProperty("web.cors-allow-credentials", "TRUE");
        properties.setProperty("web.cors-max-age-seconds", "120");
        properties.setProperty("web.cors-allow-wildcard-with-credentials", "false");
        properties.setProperty("web.secure-cookies-relaxed", "true");
        properties.setProperty("web.access-log-enabled", "false");
        properties.setProperty("web.access-log-level", "Detailed");
        properties.setProperty("web.api-document-http-enabled", "true");
        properties.setProperty("web.api-document-title", "Loaded Title");
        properties.setProperty("web.api-document-version", "1.0.0");
        properties.setProperty("web.max-body-size-bytes", "2097152");
        properties.setProperty("web.min-threads", "4");
        properties.setProperty("web.max-threads", "100");
        properties.setProperty("web.idle-timeout-seconds", "45");
        properties.setProperty("web.max-header-size-bytes", "16384");
        properties.setProperty("web.max-connections", "500");
        properties.setProperty("web.min-request-data-rate-bytes-per-second", "2048");
        properties.setProperty("web.page-size-max", "250");
        properties.setProperty("web.trusted-proxies", " 203.0.113.7 , 192.0.2.0/24 ,, ");

        KekropWebConfig config = loadFrom(properties);

        assertThat(config.port()).isEqualTo(9090);
        assertThat(config.maxUploadSizePerFileBytes()).isEqualTo(1000L);
        assertThat(config.maxUploadSizePerRequestBytes()).isEqualTo(5000L);
        assertThat(config.corsAllowedOrigins())
                .containsExactly("https://a.example", "https://b.example");
        assertThat(config.corsAllowCredentials()).isTrue();
        assertThat(config.corsMaxAgeSeconds()).isEqualTo(120);
        assertThat(config.corsAllowWildcardWithCredentials()).isFalse();
        assertThat(config.secureCookiesRelaxed()).isTrue();
        assertThat(config.accessLogEnabled()).isFalse();
        assertThat(config.accessLogLevel()).isEqualTo(KekropWebConfig.AccessLogLevel.DETAILED);
        assertThat(config.apiDocumentServedOverHttp()).isTrue();
        assertThat(config.apiDocumentTitle()).isEqualTo("Loaded Title");
        assertThat(config.apiDocumentVersion()).isEqualTo("1.0.0");
        assertThat(config.maxBodySizeBytes()).isEqualTo(2097152L);
        assertThat(config.minThreads()).isEqualTo(4);
        assertThat(config.maxThreads()).isEqualTo(100);
        assertThat(config.idleTimeoutSeconds()).isEqualTo(45);
        assertThat(config.maxHeaderSizeBytes()).isEqualTo(16384);
        assertThat(config.maxConnections()).isEqualTo(500);
        assertThat(config.minRequestDataRateBytesPerSecond()).isEqualTo(2048L);
        assertThat(config.pageSizeMax()).isEqualTo(250);
        assertThat(config.trustedProxies()).containsExactly("203.0.113.7", "192.0.2.0/24");
    }

    // WEB-CORE-CONFIG-14 / WEB-CORE-CONFIG-9: the two document keys are read, overridden and
    // defaulted.
    @Test
    void readsTheApiDocumentTitleAndVersionAndDefaultsEachWhenAbsent() {
        Properties both = new Properties();
        both.setProperty("web.api-document-title", "Shop API");
        both.setProperty("web.api-document-version", "3.4.5");
        KekropWebConfig overridden = loadFrom(both);
        assertThat(overridden.apiDocumentTitle()).isEqualTo("Shop API");
        assertThat(overridden.apiDocumentVersion()).isEqualTo("3.4.5");

        KekropWebConfig titleOnly = loadFrom(propertiesOf("web.api-document-title", "Only Title"));
        assertThat(titleOnly.apiDocumentTitle()).isEqualTo("Only Title");
        assertThat(titleOnly.apiDocumentVersion())
                .isEqualTo(KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);

        KekropWebConfig versionOnly = loadFrom(propertiesOf("web.api-document-version", "7"));
        assertThat(versionOnly.apiDocumentTitle())
                .isEqualTo(KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE);
        assertThat(versionOnly.apiDocumentVersion()).isEqualTo("7");
    }

    // WEB-CORE-CONFIG-14: a blank value is a configuration error naming the key, never the default.
    @Test
    void aBlankApiDocumentTitleOrVersionFailsLoadingNamingTheKey() {
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.api-document-title", "   ")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("web.api-document-title");
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.api-document-title", "")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("web.api-document-title");
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.api-document-version", "   ")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("web.api-document-version");
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.api-document-version", "")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("web.api-document-version");
    }

    @Test
    void rejectsANonIntegerPageSizeMax() {
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.page-size-max", "lots")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("page-size-max")
                .hasMessageContaining("lots");
    }

    @Test
    void propagatesKekropWebConfigsOwnPageSizeMaxLowerBoundValidation() {
        // A parseable-but-too-low page-size maximum must still fail startup through the config's
        // own
        // compact constructor, never silently pass the loader.
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.page-size-max", "24")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("pageSizeMax")
                .hasMessageContaining("24");
    }

    @Test
    void ignoresAnUnrelatedPrefixEntry() {
        // A file entry under a different module's own prefix must never leak into this loader's
        // result.
        KekropWebConfig config = loadFrom(propertiesOf("database.port", "5432"));

        assertThat(config.port()).isEqualTo(KekropWebConfig.DEFAULT_PORT);
    }

    @Test
    void rejectsANonIntegerPort() {
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.port", "not-a-number")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("port")
                .hasMessageContaining("not-a-number");
    }

    @Test
    void rejectsANonLongUploadLimit() {
        assertThatThrownBy(
                        () -> loadFrom(propertiesOf("web.max-upload-size-per-file-bytes", "huge")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("max-upload-size-per-file-bytes")
                .hasMessageContaining("huge");
    }

    @Test
    void rejectsANonBooleanFlag() {
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.cors-allow-credentials", "yes")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("cors-allow-credentials")
                .hasMessageContaining("yes");
    }

    @Test
    void rejectsAnUnrecognizedAccessLogLevel() {
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.access-log-level", "verbose")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("access-log-level")
                .hasMessageContaining("verbose");
    }

    @Test
    void propagatesKekropWebConfigsOwnConstructionTimeValidation() {
        // A parseable-but-invalid value (a negative port) must still fail through the config's own
        // compact constructor, never silently pass the loader.
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.port", "-1")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("port")
                .hasMessageContaining("-1");
    }

    @Test
    void loadRejectsANullClassLoader() {
        //noinspection DataFlowIssue - intentional null argument for a fail-fast test
        assertThatThrownBy(() -> KekropWebConfigLoader.load(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("classLoader");
    }

    @Test
    void loadReadsThroughTheRealClasspathResource() {
        // src/test/resources/kekrop.properties carries this exact key, so this exercises the real
        // KekropConfigSource.load(...) path against a real classpath resource, end to end, not only
        // the
        // synthetic loader above. Explicit empty environment: without it, a real WEB_PORT on
        // the machine running the build could silently override the file's own 19090, making this
        // assertion pass for the wrong reason or fail outright.
        KekropWebConfig config = KekropWebConfigLoader.load(getClass().getClassLoader(), Map.of());

        assertThat(config.port()).isEqualTo(19090);
    }

    @Test
    void rejectsANonLongBodySizeLimit() {
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.max-body-size-bytes", "huge")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("max-body-size-bytes")
                .hasMessageContaining("huge");
    }

    // Pins: WEB-CORE-BODY-6, WEB-CORE-CONFIG-9
    @Test
    void readsTheMinimumRequestDataRateKeyAndAcceptsZero() {
        assertThat(
                        loadFrom(propertiesOf("web.min-request-data-rate-bytes-per-second", " 0 "))
                                .minRequestDataRateBytesPerSecond())
                .isZero();
        assertThat(
                        loadFrom(propertiesOf("web.min-request-data-rate-bytes-per-second", "4096"))
                                .minRequestDataRateBytesPerSecond())
                .isEqualTo(4096L);
    }

    // Pins: WEB-CORE-CONFIG-15
    @Test
    void rejectsANonNumberMinimumRequestDataRateNamingTheKeyAndTheRawValue() {
        assertThatThrownBy(() ->
                        loadFrom(
                                propertiesOf("web.min-request-data-rate-bytes-per-second", "fast")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("min-request-data-rate-bytes-per-second")
                .hasMessageContaining("fast");
    }

    // Pins: WEB-CORE-CONFIG-15, WEB-CORE-CONFIG-6
    @Test
    void propagatesTheConstructorsRejectionOfANegativeMinimumRequestDataRate() {
        assertThatThrownBy(() ->
                        loadFrom(propertiesOf("web.min-request-data-rate-bytes-per-second", "-5")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("minRequestDataRateBytesPerSecond")
                .hasMessageContaining("-5");
    }

    @Test
    void rejectsANonIntegerJettyLimit() {
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.max-threads", "not-a-number")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("max-threads")
                .hasMessageContaining("not-a-number");
    }

    @Test
    void propagatesKekropWebConfigsOwnMinMaxThreadsValidation() {
        Properties properties = new Properties();
        properties.setProperty("web.min-threads", "50");
        properties.setProperty("web.max-threads", "10");

        assertThatThrownBy(() -> loadFrom(properties))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("50")
                .hasMessageContaining("10");
    }

    @Test
    void propagatesKekropWebConfigsOwnTrustedProxiesValidation() {
        // A syntactically-present-but-invalid entry must still fail through KekropWebConfig's own
        // compact constructor, never silently pass the loader.
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.trusted-proxies", "not-an-address")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("not-an-address");
    }

    @Test
    void loadPrefersEnvironmentOverFile() {
        // The half of KekropConfigSource's environment-over-file precedence nothing in this class
        // proved
        // before — KekropConfigSourceTest already proves the mechanism itself (see the class
        // Javadoc), this only proves that this loader's own keys resolve through it correctly.
        Properties properties = new Properties();
        properties.setProperty("web.port", "9090");
        properties.setProperty("web.cors-max-age-seconds", "120");
        Map<String, String> environment = Map.of("WEB_PORT", "7070");

        KekropWebConfig config =
                KekropWebConfigLoader.load(classLoaderServing(properties), environment);

        assertThat(config.port())
                .as("the environment entry must win over the file's own web.port")
                .isEqualTo(7070);
        // A key with no matching environment entry still comes from the file — the environment
        // overrides per-key, it does not blank out the rest of the file.
        assertThat(config.corsMaxAgeSeconds()).isEqualTo(120);
    }

    @Test
    void numbersBooleansAndTheLogLevelAreTrimmedBeforeParsing() {
        Properties properties = new Properties();
        properties.setProperty("web.port", " 9091 ");
        properties.setProperty("web.secure-cookies-relaxed", " TRUE ");
        properties.setProperty("web.access-log-level", " detailed ");

        KekropWebConfig config = loadFrom(properties);

        assertThat(config.port()).isEqualTo(9091);
        assertThat(config.secureCookiesRelaxed()).isTrue();
        assertThat(config.accessLogLevel()).isEqualTo(KekropWebConfig.AccessLogLevel.DETAILED);
    }

    @Test
    void bothLoadEntryPointsArePublicAndTheExplicitEnvironmentOneRejectsNulls() throws Exception {
        assertThat(
                        java.lang.reflect.Modifier.isPublic(
                                KekropWebConfigLoader.class
                                        .getMethod("load", ClassLoader.class)
                                        .getModifiers()))
                .isTrue();
        assertThat(
                        java.lang.reflect.Modifier.isPublic(
                                KekropWebConfigLoader.class
                                        .getMethod("load", ClassLoader.class, Map.class)
                                        .getModifiers()))
                .isTrue();
        assertThat(
                        KekropWebConfigLoader.class
                                .getMethod("load", ClassLoader.class, Map.class)
                                .getReturnType())
                .isEqualTo(KekropWebConfig.class);

        assertThatThrownBy(() -> KekropWebConfigLoader.load(getClass().getClassLoader(), nothing()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> KekropWebConfigLoader.load(nothing(), Map.of()))
                .isInstanceOf(NullPointerException.class);
    }

    /**
     * A null the data-flow inspection cannot see through: the fail-fast tests pass it on purpose, and a literal
     * {@code null} would be reported as a violated parameter contract.
     */
    private static <T> T nothing() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    // Pins: WEB-CORE-CONFIG-18, WEB-CORE-CONFIG-9
    @Test
    void readsTheCorsExposedHeadersKeyParsedTrimmedAndWithEmptyTokensDropped() {
        KekropWebConfig config =
                loadFrom(
                        propertiesOf(
                                "web.cors-exposed-headers",
                                " ETag , Retry-After,, X-Total-Count ,"));

        assertThat(config.corsExposedHeaders())
                .containsExactly("ETag", "Retry-After", "X-Total-Count");
    }

    // Pins: WEB-CORE-CONFIG-18
    @Test
    void theCorsExposedHeadersKeyIsEmptyWhenAbsentOrBlank() {
        assertThat(loadFrom(new Properties()).corsExposedHeaders()).isEmpty();
        assertThat(loadFrom(propertiesOf("web.cors-exposed-headers", "  ")).corsExposedHeaders())
                .isEmpty();
    }

    // Pins: WEB-CORE-CONFIG-18
    @Test
    void readsTheCorsExposedHeadersFromTheEnvironmentToo() {
        KekropWebConfig config =
                KekropWebConfigLoader.load(
                        classLoaderServing(new Properties()),
                        Map.of("WEB_CORS_EXPOSED_HEADERS", "ETag,Retry-After"));

        assertThat(config.corsExposedHeaders()).containsExactly("ETag", "Retry-After");
    }

    // Pins: WEB-CORE-CONFIG-18
    @Test
    void propagatesTheConstructorsRejectionOfAWildcardAndANonTokenExposedHeader() {
        assertThatThrownBy(() -> loadFrom(propertiesOf("web.cors-exposed-headers", "ETag,*")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("*");
        assertThatThrownBy(
                        () -> loadFrom(propertiesOf("web.cors-exposed-headers", "ETag,bad name")))
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("bad name");
    }
}
