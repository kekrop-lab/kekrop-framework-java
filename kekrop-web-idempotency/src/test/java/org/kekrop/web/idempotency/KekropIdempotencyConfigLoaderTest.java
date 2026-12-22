package org.kekrop.web.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropConfigSource;

/**
 * Oracle for {@link KekropIdempotencyConfigLoader}: the three keys at the prefix {@code web-idempotency},
 * their defaults, the environment-over-file precedence of the shared config source, and the startup
 * failure that names the key and the raw value of a bad one. A hand-built class loader serves a
 * synthetic {@code kekrop.properties}, and every case passes an explicit environment, so no real
 * {@code WEB_IDEMPOTENCY_*} variable of the machine running the build can perturb a result.
 */
// Pins WEB-IDEMPOTENCY-CONFIG-1
// Pins WEB-IDEMPOTENCY-CONFIG-2
@DisplayName("KekropIdempotencyConfigLoader")
class KekropIdempotencyConfigLoaderTest {

    private static final String KEY_DATABASE_NAME = "web-idempotency.database-name";
    private static final String KEY_WAIT = "web-idempotency.wait-timeout-seconds";
    private static final String KEY_INTERVAL = "web-idempotency.cleanup-interval-minutes";

    /** Serves {@code properties} as the one {@code kekrop.properties} of the classpath. */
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

    private static @NotNull URL fakeResourceUrl(byte @NotNull [] content)
            throws MalformedURLException {
        return URL.of(
                URI.create("test:/kekrop-web-idempotency/" + KekropConfigSource.RESOURCE_NAME),
                new URLStreamHandler() {
                    @Override
                    protected URLConnection openConnection(URL url) {
                        return new URLConnection(url) {
                            @Override
                            public void connect() {
                                // The content is served directly below.
                            }

                            @Override
                            public InputStream getInputStream() {
                                return new ByteArrayInputStream(content);
                            }
                        };
                    }
                });
    }

    private static @NotNull Properties propertiesOf(@NotNull String key, @NotNull String value) {
        Properties properties = new Properties();
        properties.setProperty(key, value);
        return properties;
    }

    private static @NotNull KekropIdempotencyConfig loadFrom(@NotNull Properties properties) {
        return KekropIdempotencyConfigLoader.load(classLoaderServing(properties), Map.of());
    }

    @Test
    @DisplayName(
            "with no key set the database is the default one (absent), the wait is 10 seconds and the "
                    + "cleanup runs every 60 minutes")
    void defaultsApplyWhenNothingIsSet() {
        KekropIdempotencyConfig config = loadFrom(new Properties());

        assertThat(config.databaseName()).isNull();
        assertThat(config.waitTimeoutSeconds()).isEqualTo(10);
        assertThat(config.cleanupIntervalMinutes()).isEqualTo(60);
        assertThat(KekropIdempotencyConfig.DEFAULT_WAIT_TIMEOUT_SECONDS).isEqualTo(10);
        assertThat(KekropIdempotencyConfig.DEFAULT_CLEANUP_INTERVAL_MINUTES).isEqualTo(60);
    }

    @Test
    @DisplayName("the prefix is web-idempotency")
    void prefixIsWebIdempotency() {
        assertThat(KekropIdempotencyConfigLoader.PREFIX).isEqualTo("web-idempotency");
    }

    @Test
    @DisplayName("every key is read from the properties file at the web-idempotency prefix")
    void everyKeyIsReadFromTheFile() {
        Properties properties = new Properties();
        properties.setProperty(KEY_DATABASE_NAME, "reports");
        properties.setProperty(KEY_WAIT, "25");
        properties.setProperty(KEY_INTERVAL, "15");

        KekropIdempotencyConfig config = loadFrom(properties);

        assertThat(config.databaseName()).isEqualTo("reports");
        assertThat(config.waitTimeoutSeconds()).isEqualTo(25);
        assertThat(config.cleanupIntervalMinutes()).isEqualTo(15);
    }

    @Test
    @DisplayName(
            "an environment variable such as WEB_IDEMPOTENCY_WAIT_TIMEOUT_SECONDS overrides the file")
    void environmentOverridesTheFile() {
        Properties properties = new Properties();
        properties.setProperty(KEY_WAIT, "25");
        properties.setProperty(KEY_INTERVAL, "15");

        KekropIdempotencyConfig config =
                KekropIdempotencyConfigLoader.load(
                        classLoaderServing(properties),
                        Map.of(
                                "WEB_IDEMPOTENCY_WAIT_TIMEOUT_SECONDS", "7",
                                "WEB_IDEMPOTENCY_DATABASE_NAME", "from-env"));

        assertThat(config.waitTimeoutSeconds()).isEqualTo(7);
        assertThat(config.databaseName()).isEqualTo("from-env");
        assertThat(config.cleanupIntervalMinutes())
                .as("not overridden, so the file value stands")
                .isEqualTo(15);
    }

    @Test
    @DisplayName(
            "a wait-timeout-seconds that is not an integer or is below 1 fails naming the key and the raw value")
    void badWaitTimeoutFailsNamingTheKeyAndTheValue() {
        for (String bad : List.of("abc", "0", "-5", "1.5", "10s")) {
            assertThatThrownBy(() -> loadFrom(propertiesOf(KEY_WAIT, bad)))
                    .as("wait-timeout-seconds = '%s'", bad)
                    .isInstanceOf(RuntimeException.class)
                    .hasMessageContaining("wait-timeout-seconds")
                    .hasMessageContaining(bad);
        }
    }

    @Test
    @DisplayName(
            "a cleanup-interval-minutes that is not an integer or is below 1 fails naming the key and the raw value")
    void badCleanupIntervalFailsNamingTheKeyAndTheValue() {
        for (String bad : List.of("abc", "0", "-5", "1.5", "60m")) {
            assertThatThrownBy(() -> loadFrom(propertiesOf(KEY_INTERVAL, bad)))
                    .as("cleanup-interval-minutes = '%s'", bad)
                    .isInstanceOf(RuntimeException.class)
                    .hasMessageContaining("cleanup-interval-minutes")
                    .hasMessageContaining(bad);
        }
    }

    @Test
    @DisplayName("a database-name that is present but blank fails naming the key")
    void blankDatabaseNameFailsNamingTheKey() {
        assertThatThrownBy(() -> loadFrom(propertiesOf(KEY_DATABASE_NAME, "   ")))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("database-name");
    }

    @Test
    @DisplayName(
            "a bad environment value fails too and is never replaced by the default or the file value")
    void badEnvironmentValueFailsEvenWhenTheFileIsValid() {
        Properties properties = propertiesOf(KEY_WAIT, "25");

        assertThatThrownBy(() ->
                        KekropIdempotencyConfigLoader.load(
                                classLoaderServing(properties),
                                Map.of("WEB_IDEMPOTENCY_WAIT_TIMEOUT_SECONDS", "soon")))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("wait-timeout-seconds")
                .hasMessageContaining("soon");
    }
}
