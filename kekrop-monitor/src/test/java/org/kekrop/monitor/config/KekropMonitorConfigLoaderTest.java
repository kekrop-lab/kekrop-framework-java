package org.kekrop.monitor.config;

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
import org.kekrop.monitor.KekropMonitorException;

/**
 * Oracle for {@link KekropMonitorConfigLoader}: it must resolve every {@link KekropMonitorConfig} value
 * through the shared {@link KekropConfigSource} at the {@value KekropMonitorConfigLoader#PREFIX} prefix
 * — never a standalone {@code Properties} read of its own — and let {@link KekropMonitorConfig}'s own
 * compact constructor enforce value-level validation.
 * <p>
 * {@link KekropConfigSource}'s own precedence (environment variable &rarr; file &rarr; default) is
 * already exercised end-to-end in {@code kekrop-lifecycle}'s own {@code KekropConfigSourceTest}; this
 * class does not re-prove that precedence, only that this loader reads the right keys and parses them
 * correctly. Every case passes an explicit environment map through the package-private
 * {@code load(ClassLoader, Map)} test seam (mirrors {@code KekropWebConfigLoaderTest}'s identical seam):
 * without it, a real {@code MONITOR_*} variable on the machine running the build could silently perturb
 * an assertion below.
 */
class KekropMonitorConfigLoaderTest {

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
                URI.create("test:/kekrop-monitor/" + KekropConfigSource.RESOURCE_NAME),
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

    private static @NotNull KekropMonitorConfig loadFrom(@NotNull Properties properties) {
        return KekropMonitorConfigLoader.load(classLoaderServing(properties), Map.of());
    }

    private static @NotNull Properties propertiesOf(@NotNull String key, @NotNull String value) {
        Properties properties = new Properties();
        properties.setProperty(key, value);
        return properties;
    }

    // Pins: MONITOR-CONFIG-1
    @Test
    void loadsEveryDefaultWhenNoPropertiesFileIsOnTheClasspath() throws Exception {
        try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
            KekropMonitorConfig config = KekropMonitorConfigLoader.load(empty, Map.of());

            assertThat(config.enabled()).isEqualTo(KekropMonitorConfig.DEFAULT_ENABLED);
            assertThat(config.port()).isEqualTo(KekropMonitorConfig.DEFAULT_PORT);
            assertThat(config.checkTimeoutSeconds())
                    .isEqualTo(KekropMonitorConfig.DEFAULT_CHECK_TIMEOUT_SECONDS);
        }
    }

    // Pins: MONITOR-CONFIG-4, MONITOR-CONFIG-5
    @Test
    void loadsEveryValueFromThePropertiesFile() {
        Properties properties = new Properties();
        properties.setProperty("monitor.enabled", "FALSE");
        properties.setProperty("monitor.port", "0");
        properties.setProperty("monitor.check-timeout-seconds", "5");

        KekropMonitorConfig config = loadFrom(properties);

        assertThat(config.enabled()).isFalse();
        assertThat(config.port()).isZero();
        assertThat(config.checkTimeoutSeconds()).isEqualTo(5);
    }

    // Pins: MONITOR-CONFIG-4
    @Test
    void ignoresAnUnrelatedPrefixEntry() {
        KekropMonitorConfig config = loadFrom(propertiesOf("web.port", "9090"));

        assertThat(config.port()).isEqualTo(KekropMonitorConfig.DEFAULT_PORT);
    }

    // Pins: MONITOR-CONFIG-6
    @Test
    void rejectsANonIntegerPort() {
        assertThatThrownBy(() -> loadFrom(propertiesOf("monitor.port", "not-a-number")))
                .isInstanceOf(KekropMonitorException.class)
                .hasMessageContaining("port")
                .hasMessageContaining("not-a-number");
    }

    // Pins: MONITOR-CONFIG-6
    @Test
    void rejectsANonBooleanEnabledFlag() {
        assertThatThrownBy(() -> loadFrom(propertiesOf("monitor.enabled", "yes")))
                .isInstanceOf(KekropMonitorException.class)
                .hasMessageContaining("enabled")
                .hasMessageContaining("yes");
    }

    // Pins: MONITOR-CONFIG-3
    @Test
    void propagatesKekropMonitorConfigsOwnConstructionTimeValidation() {
        // A parseable-but-invalid value (a negative check timeout) must still fail through the
        // config's
        // own compact constructor, never silently pass the loader.
        assertThatThrownBy(() -> loadFrom(propertiesOf("monitor.check-timeout-seconds", "-1")))
                .isInstanceOf(KekropMonitorException.class)
                .hasMessageContaining("checkTimeoutSeconds");
    }

    // Pins: MONITOR-CONFIG-5
    @Test
    void anEnvironmentEntryOverridesTheFileValue() {
        Properties properties = propertiesOf("monitor.port", "9999");

        KekropMonitorConfig config =
                KekropMonitorConfigLoader.load(
                        classLoaderServing(properties), Map.of("MONITOR_PORT", "7070"));

        assertThat(config.port()).isEqualTo(7070);
    }

    // Pins: MONITOR-CONFIG-7
    @Test
    void surroundingWhitespaceInAValueIsIgnored() {
        KekropMonitorConfig config = loadFrom(propertiesOf("monitor.port", " 8082 "));

        assertThat(config.port()).isEqualTo(8082);
    }

    // Pins: MONITOR-CONFIG-7
    @Test
    void rejectsANonIntegerCheckTimeoutNamingTheKeyAndTheValue() {
        assertThatThrownBy(() -> loadFrom(propertiesOf("monitor.check-timeout-seconds", "soon")))
                .isInstanceOf(KekropMonitorException.class)
                .hasMessageContaining("check-timeout-seconds")
                .hasMessageContaining("soon");
    }

    // Pins: MONITOR-CONFIG-7
    @Test
    void theCheckTimeoutEnvironmentVariableOverridesTheFileValue() {
        Properties properties = propertiesOf("monitor.check-timeout-seconds", "3");

        KekropMonitorConfig config =
                KekropMonitorConfigLoader.load(
                        classLoaderServing(properties),
                        Map.of("MONITOR_CHECK_TIMEOUT_SECONDS", "7"));

        assertThat(config.checkTimeoutSeconds()).isEqualTo(7);
    }
}
