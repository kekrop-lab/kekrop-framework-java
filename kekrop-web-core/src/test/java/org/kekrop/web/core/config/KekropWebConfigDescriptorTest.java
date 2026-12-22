package org.kekrop.web.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropConfigDescriptorReader;
import org.kekrop.lifecycle.KekropConfigKeyDescriptor;

/**
 * Drift guard for {@code kekrop-web-core}'s own shipped
 * {@value KekropConfigDescriptorReader#RESOURCE_NAME} (the "(b)"): asserts the
 * descriptor declares exactly the key set {@link KekropWebConfigLoader} actually reads, that every
 * declared default equals the matching {@link KekropWebConfig} {@code DEFAULT_*} constant, and that no
 * {@code web.*} key is flagged a secret — so the descriptor can never silently drift from the code it
 * describes. Mirrors {@code kekrop-database-core}'s own {@code KekropDatabaseConfigDescriptorTest}.
 * <p>
 * Reads the resource through the real classpath (this test class's own class loader), never a fake
 * fixture — the point of this oracle is that the file actually shipped under
 * {@code src/main/resources} round-trips through {@link KekropConfigDescriptorReader} correctly.
 *
 * <p>Pins {@code WEB-CORE-CONFIG-11}, {@code WEB-CORE-CONFIG-14}, {@code WEB-CORE-CONFIG-18}, {@code WEB-CORE-BODY-6}.
 */
class KekropWebConfigDescriptorTest {

    @NotNull
    private static List<KekropConfigKeyDescriptor> webDescriptors() {
        return KekropConfigDescriptorReader.load(
                        KekropWebConfigDescriptorTest.class.getClassLoader())
                .stream()
                .filter(descriptor ->
                        descriptor.key().startsWith(KekropWebConfigLoader.PREFIX + "."))
                .toList();
    }

    @NotNull
    private static Map<String, KekropConfigKeyDescriptor> webDescriptorsByKey() {
        return webDescriptors().stream()
                .collect(
                        Collectors.toMap(KekropConfigKeyDescriptor::key, descriptor -> descriptor));
    }

    @NotNull
    private static String key(@NotNull String suffix) {
        return KekropWebConfigLoader.PREFIX + "." + suffix;
    }

    @Test
    void declaresExactlyTheKeysTheLoaderReads() {
        Set<String> descriptorKeys =
                webDescriptors().stream()
                        .map(KekropConfigKeyDescriptor::key)
                        .collect(Collectors.toSet());

        assertThat(descriptorKeys)
                .containsExactlyInAnyOrder(
                        key(KekropWebConfigLoader.KEY_PORT),
                        key(KekropWebConfigLoader.KEY_MAX_UPLOAD_SIZE_PER_FILE_BYTES),
                        key(KekropWebConfigLoader.KEY_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES),
                        key(KekropWebConfigLoader.KEY_CORS_ALLOWED_ORIGINS),
                        key(KekropWebConfigLoader.KEY_CORS_EXPOSED_HEADERS),
                        key(KekropWebConfigLoader.KEY_CORS_ALLOW_CREDENTIALS),
                        key(KekropWebConfigLoader.KEY_CORS_MAX_AGE_SECONDS),
                        key(KekropWebConfigLoader.KEY_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS),
                        key(KekropWebConfigLoader.KEY_SECURE_COOKIES_RELAXED),
                        key(KekropWebConfigLoader.KEY_ACCESS_LOG_ENABLED),
                        key(KekropWebConfigLoader.KEY_ACCESS_LOG_LEVEL),
                        key(KekropWebConfigLoader.KEY_API_DOCUMENT_HTTP_ENABLED),
                        key(KekropWebConfigLoader.KEY_API_DOCUMENT_TITLE),
                        key(KekropWebConfigLoader.KEY_API_DOCUMENT_VERSION),
                        key(KekropWebConfigLoader.KEY_MAX_BODY_SIZE_BYTES),
                        key(KekropWebConfigLoader.KEY_MIN_THREADS),
                        key(KekropWebConfigLoader.KEY_MAX_THREADS),
                        key(KekropWebConfigLoader.KEY_IDLE_TIMEOUT_SECONDS),
                        key(KekropWebConfigLoader.KEY_MAX_HEADER_SIZE_BYTES),
                        key(KekropWebConfigLoader.KEY_MAX_CONNECTIONS),
                        key(KekropWebConfigLoader.KEY_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND),
                        key(KekropWebConfigLoader.KEY_PAGE_SIZE_MAX),
                        key(KekropWebConfigLoader.KEY_TRUSTED_PROXIES));
    }

    @Test
    void defaultsMatchKekropWebConfigsOwnDefaults() {
        Map<String, KekropConfigKeyDescriptor> byKey = webDescriptorsByKey();

        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_PORT)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_PORT));
        assertThat(
                        byKey.get(key(KekropWebConfigLoader.KEY_MAX_UPLOAD_SIZE_PER_FILE_BYTES))
                                .defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_FILE_BYTES));
        assertThat(
                        byKey.get(key(KekropWebConfigLoader.KEY_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES))
                                .defaultValue())
                .isEqualTo(
                        String.valueOf(KekropWebConfig.DEFAULT_MAX_UPLOAD_SIZE_PER_REQUEST_BYTES));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_CORS_ALLOWED_ORIGINS)).defaultValue())
                .isEqualTo(String.join(",", KekropWebConfig.DEFAULT_CORS_ALLOWED_ORIGINS));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_CORS_EXPOSED_HEADERS)).defaultValue())
                .isEqualTo(String.join(",", KekropWebConfig.DEFAULT_CORS_EXPOSED_HEADERS));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_CORS_ALLOW_CREDENTIALS)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_CORS_ALLOW_CREDENTIALS));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_CORS_MAX_AGE_SECONDS)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_CORS_MAX_AGE_SECONDS));
        assertThat(
                        byKey.get(
                                        key(
                                                KekropWebConfigLoader
                                                        .KEY_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS))
                                .defaultValue())
                .isEqualTo(
                        String.valueOf(
                                KekropWebConfig.DEFAULT_CORS_ALLOW_WILDCARD_WITH_CREDENTIALS));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_SECURE_COOKIES_RELAXED)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_SECURE_COOKIES_RELAXED));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_ACCESS_LOG_ENABLED)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_ACCESS_LOG_ENABLED));
        // The descriptor's own default text is lower-case ("basic"/"detailed", matching what a user
        // actually types into kekrop.properties/the env var -
        // KekropWebConfigLoader#parseAccessLogLevel
        // accepts it case-insensitively), unlike AccessLogLevel#toString()'s upper-case enum name.
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_ACCESS_LOG_LEVEL)).defaultValue())
                .isEqualTo(
                        KekropWebConfig.DEFAULT_ACCESS_LOG_LEVEL.name().toLowerCase(Locale.ROOT));
        assertThat(
                        byKey.get(key(KekropWebConfigLoader.KEY_API_DOCUMENT_HTTP_ENABLED))
                                .defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_API_DOCUMENT_SERVED_OVER_HTTP));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_API_DOCUMENT_TITLE)).defaultValue())
                .isEqualTo(KekropWebConfig.DEFAULT_API_DOCUMENT_TITLE);
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_API_DOCUMENT_VERSION)).defaultValue())
                .isEqualTo(KekropWebConfig.DEFAULT_API_DOCUMENT_VERSION);
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_MAX_BODY_SIZE_BYTES)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_MAX_BODY_SIZE_BYTES));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_MIN_THREADS)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_MIN_THREADS));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_MAX_THREADS)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_MAX_THREADS));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_IDLE_TIMEOUT_SECONDS)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_IDLE_TIMEOUT_SECONDS));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_MAX_HEADER_SIZE_BYTES)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_MAX_HEADER_SIZE_BYTES));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_MAX_CONNECTIONS)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_MAX_CONNECTIONS));
        assertThat(
                        byKey.get(
                                        key(
                                                KekropWebConfigLoader
                                                        .KEY_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND))
                                .defaultValue())
                .isEqualTo(
                        String.valueOf(
                                KekropWebConfig.DEFAULT_MIN_REQUEST_DATA_RATE_BYTES_PER_SECOND));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_PAGE_SIZE_MAX)).defaultValue())
                .isEqualTo(String.valueOf(KekropWebConfig.DEFAULT_PAGE_SIZE_MAX));
        assertThat(byKey.get(key(KekropWebConfigLoader.KEY_TRUSTED_PROXIES)).defaultValue())
                .isEqualTo(String.join(",", KekropWebConfig.DEFAULT_TRUSTED_PROXIES));
    }

    @Test
    void noWebKeyIsFlaggedSecret() {
        assertThat(webDescriptors())
                .allSatisfy(descriptor -> assertThat(descriptor.secret()).isFalse());
    }

    @Test
    void everyDescribedKeyCarriesANonBlankTypeAndDescription() {
        assertThat(webDescriptors())
                .allSatisfy(descriptor -> {
                    assertThat(descriptor.type()).isNotBlank();
                    assertThat(descriptor.description()).isNotBlank();
                });
    }
}
