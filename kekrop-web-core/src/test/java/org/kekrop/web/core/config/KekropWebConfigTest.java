package org.kekrop.web.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.web.core.KekropWebCoreException;

/**
 * Oracle for {@link KekropWebConfig}'s own compact-constructor validation: "a nonsense port or a negative upload limit
 * must fail at construction with a message naming the
 * offending value").
 *
 * <p>Pins {@code WEB-CORE-CONFIG-1}, {@code WEB-CORE-CONFIG-2}, {@code WEB-CORE-CONFIG-3}, {@code WEB-CORE-CONFIG-4}, {@code WEB-CORE-CONFIG-5}, {@code WEB-CORE-CONFIG-6}, {@code WEB-CORE-CONFIG-7}, {@code WEB-CORE-CONFIG-14}, {@code WEB-CORE-CONFIG-18}, {@code WEB-CORE-BODY-6}.
 */
class KekropWebConfigTest {

    /** The real builder: every member at its documented default, so a test names only the one it varies. */
    private static @NotNull KekropWebConfig.Builder validBuilder() {
        return KekropWebConfig.builder();
    }

    @Test
    void acceptsTheAllDefaultsConfiguration() {
        KekropWebConfig config = validBuilder().build();

        assertThat(config.port()).isEqualTo(KekropWebConfig.DEFAULT_PORT);
        assertThat(config.corsAllowedOrigins()).isEmpty();
        assertThat(config.secureCookiesRelaxed()).isFalse();
        assertThat(config.apiDocumentServedOverHttp()).isFalse();
        assertThat(config.corsAllowWildcardWithCredentials()).isFalse();
        assertThat(config.pageSizeMax()).isEqualTo(KekropWebConfig.DEFAULT_PAGE_SIZE_MAX);
    }

    @Test
    void acceptsACustomPageSizeMax() {
        assertThat(validBuilder().pageSizeMax(500).build().pageSizeMax()).isEqualTo(500);
    }

    @Test
    void acceptsThePageSizeMaxLowerBoundExactly() {
        assertThat(
                        validBuilder()
                                .pageSizeMax(KekropWebConfig.MIN_PAGE_SIZE_MAX)
                                .build()
                                .pageSizeMax())
                .isEqualTo(KekropWebConfig.MIN_PAGE_SIZE_MAX);
    }

    @Test
    void rejectsAPageSizeMaxBelowTheLowerBound() {
        assertThatThrownBy(() ->
                        validBuilder().pageSizeMax(KekropWebConfig.MIN_PAGE_SIZE_MAX - 1).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("pageSizeMax")
                .hasMessageContaining(String.valueOf(KekropWebConfig.MIN_PAGE_SIZE_MAX - 1));
    }

    @Test
    void acceptsPortZeroAsAnyFreePort() {
        assertThat(validBuilder().port(0).build().port()).isZero();
    }

    @Test
    void rejectsANegativePort() {
        assertThatThrownBy(() -> validBuilder().port(-1).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("port")
                .hasMessageContaining("-1");
    }

    @Test
    void rejectsAPortAboveTheValidRange() {
        assertThatThrownBy(() -> validBuilder().port(70000).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("port")
                .hasMessageContaining("70000");
    }

    @Test
    void rejectsAZeroOrNegativeMaxUploadSizePerFile() {
        assertThatThrownBy(() -> validBuilder().maxUploadSizePerFileBytes(0).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("maxUploadSizePerFileBytes")
                .hasMessageContaining("0");
        assertThatThrownBy(() -> validBuilder().maxUploadSizePerFileBytes(-5).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("-5");
    }

    @Test
    void rejectsAZeroOrNegativeMaxUploadSizePerRequest() {
        assertThatThrownBy(() -> validBuilder().maxUploadSizePerRequestBytes(0).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("maxUploadSizePerRequestBytes");
    }

    @Test
    void rejectsAPerRequestLimitSmallerThanThePerFileLimit() {
        assertThatThrownBy(() ->
                        validBuilder()
                                .maxUploadSizePerFileBytes(1000)
                                .maxUploadSizePerRequestBytes(500)
                                .build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("1000")
                .hasMessageContaining("500");
    }

    @Test
    void rejectsANegativeCorsMaxAge() {
        assertThatThrownBy(() -> validBuilder().corsMaxAgeSeconds(-1).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("corsMaxAgeSeconds")
                .hasMessageContaining("-1");
    }

    @Test
    void rejectsABlankCorsOrigin() {
        assertThatThrownBy(() ->
                        validBuilder()
                                .corsAllowedOrigins(List.of("https://a.example", " "))
                                .build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("corsAllowedOrigins");
    }

    @Test
    void rejectsWildcardOriginWithCredentialsUnlessExplicitlyGuardedOff() {
        assertThatThrownBy(() ->
                        validBuilder()
                                .corsAllowedOrigins(List.of(KekropWebConfig.WILDCARD_ORIGIN))
                                .corsAllowCredentials(true)
                                .build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining(KekropWebConfig.WILDCARD_ORIGIN)
                .hasMessageContaining("corsAllowCredentials");
    }

    @Test
    void acceptsWildcardOriginWithCredentialsWhenExplicitlyGuardedOn() {
        KekropWebConfig config =
                validBuilder()
                        .corsAllowedOrigins(List.of(KekropWebConfig.WILDCARD_ORIGIN))
                        .corsAllowCredentials(true)
                        .corsAllowWildcardWithCredentials(true)
                        .build();

        assertThat(config.corsAllowCredentials()).isTrue();
    }

    @Test
    void defensivelyCopiesTheOriginList() {
        List<String> mutable = new ArrayList<>(List.of("https://a.example"));
        KekropWebConfig config = validBuilder().corsAllowedOrigins(mutable).build();
        mutable.add("https://b.example");

        assertThat(config.corsAllowedOrigins()).containsExactly("https://a.example");
    }

    /**
     * Oracle for the six Jetty-limit members added by {@code maxBodySizeBytes},
     * {@code minThreads}, {@code maxThreads}, {@code idleTimeoutSeconds}, {@code maxHeaderSizeBytes},
     * {@code maxConnections}.
     */
    @Test
    void acceptsTheDefaultJettyLimits() {
        KekropWebConfig config = validBuilder().build();

        assertThat(config.maxBodySizeBytes())
                .isEqualTo(KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES);
        assertThat(config.minThreads()).isEqualTo(KekropWebConfig.DEFAULT_MIN_THREADS);
        assertThat(config.maxThreads()).isEqualTo(KekropWebConfig.DEFAULT_MAX_THREADS);
        assertThat(config.idleTimeoutSeconds())
                .isEqualTo(KekropWebConfig.DEFAULT_IDLE_TIMEOUT_SECONDS);
        assertThat(config.maxHeaderSizeBytes())
                .isEqualTo(KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES);
        assertThat(config.maxConnections()).isEqualTo(KekropWebConfig.DEFAULT_MAX_CONNECTIONS);
    }

    @Test
    void rejectsAZeroOrNegativeMaxBodySize() {
        assertThatThrownBy(() -> validBuilder().maxBodySizeBytes(0).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("maxBodySizeBytes")
                .hasMessageContaining("0");
        assertThatThrownBy(() -> validBuilder().maxBodySizeBytes(-1).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("-1");
    }

    @Test
    void rejectsAZeroOrNegativeMinThreads() {
        assertThatThrownBy(() -> validBuilder().minThreads(0).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("minThreads")
                .hasMessageContaining("0");
    }

    @Test
    void rejectsAZeroOrNegativeMaxThreads() {
        assertThatThrownBy(() -> validBuilder().maxThreads(0).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("maxThreads")
                .hasMessageContaining("0");
    }

    @Test
    void rejectsMinThreadsGreaterThanMaxThreads() {
        assertThatThrownBy(() -> validBuilder().minThreads(10).maxThreads(5).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("10")
                .hasMessageContaining("5");
    }

    @Test
    void acceptsMinThreadsEqualToMaxThreads() {
        KekropWebConfig config = validBuilder().minThreads(5).maxThreads(5).build();

        assertThat(config.minThreads()).isEqualTo(5);
        assertThat(config.maxThreads()).isEqualTo(5);
    }

    @Test
    void rejectsAZeroOrNegativeIdleTimeout() {
        assertThatThrownBy(() -> validBuilder().idleTimeoutSeconds(0).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("idleTimeoutSeconds")
                .hasMessageContaining("0");
    }

    @Test
    void rejectsAZeroOrNegativeMaxHeaderSize() {
        assertThatThrownBy(() -> validBuilder().maxHeaderSizeBytes(0).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("maxHeaderSizeBytes")
                .hasMessageContaining("0");
    }

    @Test
    void rejectsANegativeMaxConnections() {
        assertThatThrownBy(() -> validBuilder().maxConnections(-1).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("maxConnections")
                .hasMessageContaining("-1");
    }

    @Test
    void acceptsZeroMaxConnectionsAsUnlimited() {
        KekropWebConfig config = validBuilder().maxConnections(0).build();

        assertThat(config.maxConnections()).isZero();
    }

    // Pins: WEB-CORE-BODY-6, WEB-CORE-CONFIG-2
    @Test
    void theMinimumRequestDataRateDefaultsTo1024BytesPerSecond() {
        KekropWebConfig config = validBuilder().build();

        assertThat(config.minRequestDataRateBytesPerSecond()).isEqualTo(1024L);
        assertThat(config.minRequestDataRateBytesPerSecond())
                .isEqualTo(KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND);
    }

    // Pins: WEB-CORE-BODY-6, WEB-CORE-CONFIG-6
    @Test
    void acceptsZeroMinimumRequestDataRateAsTheCheckDisabled() {
        KekropWebConfig config = validBuilder().minRequestDataRateBytesPerSecond(0).build();

        assertThat(config.minRequestDataRateBytesPerSecond()).isZero();
    }

    // Pins: WEB-CORE-BODY-6, WEB-CORE-CONFIG-6
    @Test
    void acceptsAPositiveMinimumRequestDataRateAndKeepsItUnchanged() {
        KekropWebConfig config =
                validBuilder().minRequestDataRateBytesPerSecond(5_000_000_000L).build();

        assertThat(config.minRequestDataRateBytesPerSecond()).isEqualTo(5_000_000_000L);
    }

    // Pins: WEB-CORE-BODY-6, WEB-CORE-CONFIG-6
    @Test
    void rejectsANegativeMinimumRequestDataRateNamingTheValue() {
        assertThatThrownBy(() -> validBuilder().minRequestDataRateBytesPerSecond(-1).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("minRequestDataRateBytesPerSecond")
                .hasMessageContaining("-1");
        assertThatThrownBy(() -> validBuilder().minRequestDataRateBytesPerSecond(-4096).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("-4096");
    }

    /**
     * Oracle for {@code trustedProxies} ({@code WEB-CORE-PROXY-2}).
     */
    @Test
    void acceptsTheDefaultEmptyTrustedProxies() {
        KekropWebConfig config = validBuilder().build();

        assertThat(config.trustedProxies()).isEmpty();
    }

    @Test
    void acceptsValidIpv4AndIpv6AddressesAndCidrRanges() {
        List<String> entries =
                List.of("203.0.113.7", "192.0.2.0/24", "2001:db8::1", "2001:db8::/32");

        KekropWebConfig config = validBuilder().trustedProxies(entries).build();

        assertThat(config.trustedProxies()).containsExactlyElementsOf(entries);
    }

    @Test
    void rejectsABlankTrustedProxiesEntry() {
        assertThatThrownBy(() -> validBuilder().trustedProxies(List.of("203.0.113.7", " ")).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("trustedProxies");
    }

    @Test
    void rejectsATrustedProxiesEntryThatIsNotAValidAddressOrCidr() {
        assertThatThrownBy(() -> validBuilder().trustedProxies(List.of("not-an-address")).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("not-an-address");
    }

    @Test
    void rejectsATrustedProxiesEntryWithACidrPrefixOutOfRangeForItsAddressFamily() {
        assertThatThrownBy(() -> validBuilder().trustedProxies(List.of("192.0.2.0/33")).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("192.0.2.0/33");
    }

    @Test
    void defensivelyCopiesTheTrustedProxiesList() {
        List<String> mutable = new ArrayList<>(List.of("203.0.113.7"));
        KekropWebConfig config = validBuilder().trustedProxies(mutable).build();
        mutable.add("198.51.100.1");

        assertThat(config.trustedProxies()).containsExactly("203.0.113.7");
    }

    private static KekropWebConfig withTitleAndVersion(String title, String version) {
        return validBuilder().apiDocumentTitle(title).apiDocumentVersion(version).build();
    }

    private static KekropWebConfig withLevelAndLists(
            KekropWebConfig.AccessLogLevel level, List<String> origins, List<String> proxies) {
        return validBuilder()
                .accessLogLevel(level)
                .corsAllowedOrigins(origins)
                .trustedProxies(proxies)
                .build();
    }

    // WEB-CORE-CONFIG-14 / WEB-CORE-CONFIG-2: defaults, override reflected unchanged.
    @Test
    void
            theApiDocumentTitleAndVersionDefaultToApiAndUnversionedAndAnOverrideIsReflectedUnchanged() {
        KekropWebConfig defaults = validBuilder().build();
        assertThat(defaults.apiDocumentTitle())
                .isEqualTo("API")
                .isEqualTo(KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE);
        assertThat(defaults.apiDocumentVersion())
                .isEqualTo("unversioned")
                .isEqualTo(KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);

        KekropWebConfig overridden =
                validBuilder().apiDocumentTitle(" Shop API ").apiDocumentVersion("1.2.3").build();
        assertThat(overridden.apiDocumentTitle()).isEqualTo(" Shop API ");
        assertThat(overridden.apiDocumentVersion()).isEqualTo("1.2.3");
    }

    // WEB-CORE-CONFIG-14: a blank or whitespace-only value is a KekropWebCoreException naming the
    // key.
    @Test
    void aBlankApiDocumentTitleOrVersionIsRejectedNamingTheKey() {
        assertThatThrownBy(() -> validBuilder().apiDocumentTitle("").build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("web.api-document-title");
        assertThatThrownBy(() -> validBuilder().apiDocumentTitle("  \t").build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("web.api-document-title");
        assertThatThrownBy(() -> validBuilder().apiDocumentVersion("").build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("web.api-document-version");
        assertThatThrownBy(() -> validBuilder().apiDocumentVersion(" ").build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("web.api-document-version");
    }

    @Test
    void aNullApiDocumentTitleOrVersionIsANullPointerException() {
        assertThatThrownBy(() -> withTitleAndVersion(null, "1.0"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("apiDocumentTitle");
        assertThatThrownBy(() -> withTitleAndVersion("API", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("apiDocumentVersion");
    }

    @Test
    void isOneRecordWithExactlyOneConstructor() {
        assertThat(KekropWebConfig.class.isRecord()).isTrue();
        assertThat(KekropWebConfig.class.getDeclaredConstructors()).hasSize(1);
    }

    @Test
    void everyDefaultConstantHasItsDocumentedValue() {
        assertThat((long) KekropWebConfig.DEFAULT_PORT).isEqualTo(8080L);
        assertThat(KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES)
                .isEqualTo(10L * 1024 * 1024);
        assertThat(KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES)
                .isEqualTo(50L * 1024 * 1024);
        assertThat(KekropWebConfig.DEFAULT_CORS_ALLOWED_ORIGINS).isEmpty();
        assertThat(KekropWebConfig.DEFAULT_CORS_ALLOW_CREDENTIALS).isFalse();
        assertThat((long) KekropWebConfig.DEFAULT_CORS_MAX_AGE_SECONDS).isEqualTo(3600L);
        assertThat(KekropWebConfig.DEFAULT_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS).isFalse();
        assertThat(KekropWebConfig.DEFAULT_SECURE_COOKIES_RELAXED).isFalse();
        assertThat(KekropWebConfig.DEFAULT_ACCESS_LOG_ENABLED).isTrue();
        assertThat(KekropWebConfig.DEFAULT_ACCESS_LOG_LEVEL)
                .isEqualTo(KekropWebConfig.AccessLogLevel.BASIC);
        assertThat(KekropWebConfig.AccessLogLevel.values())
                .containsExactly(
                        KekropWebConfig.AccessLogLevel.BASIC,
                        KekropWebConfig.AccessLogLevel.DETAILED);
        assertThat(KekropWebConfig.DEFAULT_API_DOCUMENT_SERVED_OVER_HTTP).isFalse();
        assertThat(KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES).isEqualTo(1024L * 1024);
        assertThat((long) KekropWebConfig.DEFAULT_MIN_THREADS).isEqualTo(8L);
        assertThat((long) KekropWebConfig.DEFAULT_MAX_THREADS).isEqualTo(200L);
        assertThat((long) KekropWebConfig.DEFAULT_IDLE_TIMEOUT_SECONDS).isEqualTo(30L);
        assertThat((long) KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES).isEqualTo(8192L);
        assertThat((long) KekropWebConfig.DEFAULT_MAX_CONNECTIONS).isZero();
        assertThat(KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND).isEqualTo(1024L);
        assertThat((long) KekropWebConfig.DEFAULT_PAGE_SIZE_MAX).isEqualTo(100L);
        assertThat((long) KekropWebConfig.MIN_PAGE_SIZE_MAX).isEqualTo(25L);
        assertThat(KekropWebConfig.DEFAULT_TRUSTED_PROXIES).isEmpty();
    }

    @Test
    void portAndUploadLimitBoundaries() {
        assertThat(validBuilder().port(1).build().port()).isEqualTo(1);
        assertThat(validBuilder().port(65535).build().port()).isEqualTo(65535);
        assertThatThrownBy(() -> validBuilder().port(65536).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("65536");
        assertThat(
                        validBuilder()
                                .maxUploadSizePerFileBytes(500)
                                .maxUploadSizePerRequestBytes(500)
                                .build()
                                .maxUploadSizePerRequestBytes())
                .isEqualTo(500L);
    }

    @Test
    void corsMaxAgeZeroIsAcceptedAndANullOriginEntryIsRejected() {
        assertThat(validBuilder().corsMaxAgeSeconds(0).build().corsMaxAgeSeconds()).isZero();
        List<String> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatThrownBy(() -> validBuilder().corsAllowedOrigins(withNull).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("corsAllowedOrigins");
    }

    @Test
    void aNullTrustedProxiesEntryIsRejectedWithAKekropWebCoreException() {
        List<String> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatThrownBy(() -> validBuilder().trustedProxies(withNull).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("trustedProxies");
    }

    @Test
    void aNullListOrANullAccessLogLevelIsANullPointerException() {
        assertThatThrownBy(() -> withLevelAndLists(null, List.of(), List.of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() ->
                        withLevelAndLists(KekropWebConfig.AccessLogLevel.BASIC, null, List.of()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() ->
                        withLevelAndLists(KekropWebConfig.AccessLogLevel.BASIC, List.of(), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void theHeldListsAreImmutable() {
        KekropWebConfig config =
                validBuilder()
                        .corsAllowedOrigins(List.of("https://a.example"))
                        .trustedProxies(List.of("203.0.113.7"))
                        .build();

        assertThat(config.corsAllowedOrigins()).isUnmodifiable();
        assertThat(config.trustedProxies()).isUnmodifiable();
    }

    // Pins: WEB-CORE-CONFIG-18
    @Test
    void corsExposedHeadersDefaultsToEmpty() {
        assertThat(validBuilder().build().corsExposedHeaders()).isEmpty();
        assertThat(KekropWebConfig.DEFAULT_CORS_EXPOSED_HEADERS).isEmpty();
    }

    // Pins: WEB-CORE-CONFIG-18, WEB-CORE-CONFIG-7
    @Test
    void corsExposedHeadersKeepsConfigurationOrderAndIsDefensivelyCopiedAndImmutable() {
        List<String> mutable = new ArrayList<>(List.of("ETag", "Retry-After"));
        KekropWebConfig config = validBuilder().corsExposedHeaders(mutable).build();
        mutable.add("X-Late");

        assertThat(config.corsExposedHeaders()).containsExactly("ETag", "Retry-After");
        assertThatThrownBy(() -> config.corsExposedHeaders().add("X-Other"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    // Pins: WEB-CORE-CONFIG-18
    @Test
    void acceptsTokenHeaderNamesIncludingTokenPunctuation() {
        KekropWebConfig config =
                validBuilder()
                        .corsExposedHeaders(List.of("ETag", "X-Total-Count", "x_a.b!#$%&'*+^`|~1"))
                        .build();

        assertThat(config.corsExposedHeaders())
                .containsExactly("ETag", "X-Total-Count", "x_a.b!#$%&'*+^`|~1");
    }

    // Pins: WEB-CORE-CONFIG-18
    @Test
    void rejectsTheWildcardEntryNamingIt() {
        assertThatThrownBy(() -> validBuilder().corsExposedHeaders(List.of("ETag", "*")).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("corsExposedHeaders")
                .hasMessageContaining("*");
    }

    // Pins: WEB-CORE-CONFIG-18
    @Test
    void rejectsABlankEntry() {
        assertThatThrownBy(() -> validBuilder().corsExposedHeaders(List.of("ETag", "  ")).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("corsExposedHeaders");
        assertThatThrownBy(() -> validBuilder().corsExposedHeaders(List.of("")).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("corsExposedHeaders");
    }

    // Pins: WEB-CORE-CONFIG-18
    @Test
    void rejectsANullEntry() {
        assertThatThrownBy(() ->
                        validBuilder().corsExposedHeaders(Arrays.asList("ETag", null)).build())
                .isInstanceOf(KekropWebCoreException.class)
                .hasMessageContaining("corsExposedHeaders");
    }

    // Pins: WEB-CORE-CONFIG-18
    @Test
    void rejectsANonTokenEntryNamingTheValue() {
        for (String value :
                List.of(
                        "Bad Name",
                        "Bad:Name",
                        "Bad,Name",
                        "Bad/Name",
                        "(x)",
                        "naïve",
                        "x\ty",
                        "a\"b")) {
            assertThatThrownBy(() -> validBuilder().corsExposedHeaders(List.of(value)).build())
                    .as("entry %s", value)
                    .isInstanceOf(KekropWebCoreException.class)
                    .hasMessageContaining("corsExposedHeaders")
                    .hasMessageContaining(value);
        }
    }
}
