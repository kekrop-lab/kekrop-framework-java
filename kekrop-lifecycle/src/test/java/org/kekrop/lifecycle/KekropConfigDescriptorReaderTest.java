package org.kekrop.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

/**
 * Oracle for {@link KekropConfigDescriptorReader}: discovers every
 * {@value KekropConfigDescriptorReader#RESOURCE_NAME} on the classpath, parses the four suffixed
 * properties per declared key, and fails fast on a malformed descriptor or the same key declared by two
 * distinct locations.
 * <p>
 * Every scenario here controls exactly what {@link ClassLoader#getResources(String)} reports via
 * {@link FixedResourcesClassLoader}, with fake in-memory content served through {@link #fakeResourceUrl}
 * — the identical technique {@code KekropConfigSourceTest} already uses for
 * {@value KekropConfigSource#RESOURCE_NAME}'s own one-file-rule tests.
 */
class KekropConfigDescriptorReaderTest {

    /**
     * A class loader that reports a fixed, caller-supplied list of
     * {@value KekropConfigDescriptorReader#RESOURCE_NAME} locations from {@link #getResources(String)}
     * and delegates every other lookup.
     */
    private static final class FixedResourcesClassLoader extends ClassLoader {
        @NotNull private final List<URL> resources;

        FixedResourcesClassLoader(@NotNull ClassLoader parent, @NotNull List<URL> resources) {
            super(parent);
            this.resources = resources;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            if (KekropConfigDescriptorReader.RESOURCE_NAME.equals(name)) {
                return Collections.enumeration(resources);
            }
            return super.getResources(name);
        }
    }

    @NotNull
    private static URL fakeResourceUrl(@NotNull String location, @NotNull String content)
            throws MalformedURLException {
        return URL.of(
                URI.create(location),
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
                                return new ByteArrayInputStream(
                                        content.getBytes(StandardCharsets.UTF_8));
                            }
                        };
                    }
                });
    }

    @NotNull
    private static ClassLoader classLoaderFor(@NotNull URL... resources) {
        return new FixedResourcesClassLoader(
                KekropConfigDescriptorReaderTest.class.getClassLoader(), List.of(resources));
    }

    @NotNull
    private static String descriptor(
            @NotNull String key,
            @NotNull String type,
            @NotNull String defaultValue,
            @NotNull String description,
            boolean secret) {
        return key
                + ".type="
                + type
                + "\n"
                + key
                + ".default="
                + defaultValue
                + "\n"
                + key
                + ".description="
                + description
                + "\n"
                + key
                + ".secret="
                + secret
                + "\n";
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-2.
    void noDescriptorOnTheClasspathReturnsAnEmptyList() {
        List<KekropConfigKeyDescriptor> descriptors =
                KekropConfigDescriptorReader.load(classLoaderFor());

        assertThat(descriptors).isEmpty();
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-2.
    void roundTripsEveryDeclaredField() throws MalformedURLException {
        URL location =
                fakeResourceUrl(
                        "test:/fake/web/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        descriptor(
                                "web.port", "int", "8080", "The HTTP port to listen on.", false));

        List<KekropConfigKeyDescriptor> descriptors =
                KekropConfigDescriptorReader.load(classLoaderFor(location));

        assertThat(descriptors)
                .containsExactly(
                        new KekropConfigKeyDescriptor(
                                "web.port", "int", "8080", "The HTTP port to listen on.", false));
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-3.
    void discoversDescriptorsFromMultipleDistinctLocations() throws MalformedURLException {
        // Unlike KekropConfigSource's own single kekrop.properties, MULTIPLE distinct locations are
        // the
        // expected, ordinary case here - one per configurable module's own jar.
        URL web =
                fakeResourceUrl(
                        "test:/fake/web/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        descriptor("web.port", "int", "8080", "HTTP port.", false));
        URL database =
                fakeResourceUrl(
                        "test:/fake/database/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        descriptor("database.password", "String", "", "Database password.", true));

        List<KekropConfigKeyDescriptor> descriptors =
                KekropConfigDescriptorReader.load(classLoaderFor(web, database));

        assertThat(descriptors)
                .extracting(KekropConfigKeyDescriptor::key)
                .containsExactlyInAnyOrder("web.port", "database.password");
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-4.
    void theIdenticalLocationReportedTwiceIsReadOnce() throws MalformedURLException {
        URL location =
                fakeResourceUrl(
                        "test:/fake/web/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        descriptor("web.port", "int", "8080", "HTTP port.", false));

        List<KekropConfigKeyDescriptor> descriptors =
                KekropConfigDescriptorReader.load(classLoaderFor(location, location));

        assertThat(descriptors).hasSize(1);
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-6.
    void theSameKeyDeclaredAtTwoDistinctLocationsIsRefused() throws MalformedURLException {
        URL first =
                fakeResourceUrl(
                        "test:/fake/location-one/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        descriptor("web.port", "int", "8080", "HTTP port.", false));
        URL second =
                fakeResourceUrl(
                        "test:/fake/location-two/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        descriptor("web.port", "int", "9090", "HTTP port (again).", false));

        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(first, second)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("web.port")
                .hasMessageContaining(
                        "test:/fake/location-one/" + KekropConfigDescriptorReader.RESOURCE_NAME)
                .hasMessageContaining(
                        "test:/fake/location-two/" + KekropConfigDescriptorReader.RESOURCE_NAME);
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-5.
    void aPropertyMatchingNoRecognizedSuffixIsMalformed() throws MalformedURLException {
        URL location =
                fakeResourceUrl(
                        "test:/fake/web/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        "web.port.typo=int\n");

        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(location)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("web.port.typo");
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-5.
    void aKeyMissingARequiredFieldIsMalformed() throws MalformedURLException {
        URL location =
                fakeResourceUrl(
                        "test:/fake/web/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        "web.port.type=int\nweb.port.default=8080\nweb.port.secret=false\n");

        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(location)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("web.port")
                .hasMessageContaining("description");
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-5.
    void aBlankTypeIsMalformed() throws MalformedURLException {
        URL location =
                fakeResourceUrl(
                        "test:/fake/web/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        descriptor("web.port", "", "8080", "HTTP port.", false));

        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(location)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("web.port")
                .hasMessageContaining("type");
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-5.
    void aBlankDescriptionIsMalformed() throws MalformedURLException {
        URL location =
                fakeResourceUrl(
                        "test:/fake/web/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        "web.port.type=int\nweb.port.default=8080\nweb.port.description= \nweb.port.secret=false\n");

        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(location)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("web.port")
                .hasMessageContaining("description");
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-5 and LIFECYCLE-DESCRIPTOR-10.
    void anInvalidSecretValueIsMalformed() throws MalformedURLException {
        // A strict "true"/"false" check, deliberately never Boolean.parseBoolean's lenient
        // anything-but-"true"-is-false parsing - a typo here must never silently expose a secret.
        URL location =
                fakeResourceUrl(
                        "test:/fake/database/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        descriptor("database.password", "String", "", "Database password.", false)
                                .replace("secret=false", "secret=yes"));

        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(location)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("database.password")
                .hasMessageContaining("secret");
    }

    @Test
    // Pins LIFECYCLE-DESCRIPTOR-5.
    void aKeyWithNoModulePrefixIsMalformed() throws MalformedURLException {
        URL location =
                fakeResourceUrl(
                        "test:/fake/web/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        descriptor("port", "int", "8080", "HTTP port.", false));

        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(location)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("port");
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void rejectsANullClassLoader() {
        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("classLoader");
    }

    @NotNull
    private static URL brokenResourceUrl(@NotNull String location) throws MalformedURLException {
        return URL.of(
                URI.create(location),
                new URLStreamHandler() {
                    @Override
                    protected URLConnection openConnection(URL url) {
                        return new URLConnection(url) {
                            @Override
                            public void connect() {
                                // No real connection to establish - reading always fails below.
                            }

                            @Override
                            public InputStream getInputStream() throws IOException {
                                throw new IOException("boom: simulated unreadable descriptor");
                            }
                        };
                    }
                });
    }

    @Test
    void theResourceNameIsTheFixedMetaInfPath() {
        // Pins LIFECYCLE-DESCRIPTOR-1.
        assertThat(KekropConfigDescriptorReader.RESOURCE_NAME)
                .isEqualTo("META-INF/kekrop/config-descriptor.properties");
    }

    @Test
    void theSecretFlagIsParsedStrictlyEvenForNearMissesOfTrueAndFalse()
            throws MalformedURLException {
        // Pins LIFECYCLE-DESCRIPTOR-10 (and LIFECYCLE-DESCRIPTOR-5): only the exact text true or
        // false.
        for (String nearMiss : List.of("True", "FALSE", "true ", "1")) {
            URL location =
                    fakeResourceUrl(
                            "test:/fake/database/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                            descriptor(
                                            "database.password",
                                            "String",
                                            "",
                                            "Database password.",
                                            false)
                                    .replace("secret=false", "secret=" + nearMiss));

            assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(location)))
                    .as("secret value '%s'", nearMiss)
                    .isInstanceOf(KekropLifecycleException.class)
                    .hasMessageContaining("database.password")
                    .hasMessageContaining("secret");
        }
    }

    @Test
    void identicalDeclarationsAtTwoDistinctLocationsAreStillRefused() throws MalformedURLException {
        // Pins LIFECYCLE-DESCRIPTOR-12: no leniency for identical content.
        String same = descriptor("web.port", "int", "8080", "HTTP port.", false);
        URL first =
                fakeResourceUrl(
                        "test:/fake/location-one/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        same);
        URL second =
                fakeResourceUrl(
                        "test:/fake/location-two/" + KekropConfigDescriptorReader.RESOURCE_NAME,
                        same);

        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(first, second)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("web.port");
    }

    @Test
    void theDuplicateKeyRefusalHasTheFixedWording() throws MalformedURLException {
        // Pins LIFECYCLE-DESCRIPTOR-6 (message).
        String one = "test:/fake/location-one/" + KekropConfigDescriptorReader.RESOURCE_NAME;
        String two = "test:/fake/location-two/" + KekropConfigDescriptorReader.RESOURCE_NAME;
        URL first =
                fakeResourceUrl(one, descriptor("web.port", "int", "8080", "HTTP port.", false));
        URL second = fakeResourceUrl(two, descriptor("web.port", "int", "9090", "Other.", false));

        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(first, second)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessage(
                        "Config key 'web.port' is declared by more than one config descriptor: '"
                                + one
                                + "' and '"
                                + two
                                + "'.");
    }

    @Test
    void aMalformedDescriptorMessageCarriesItsLocation() throws MalformedURLException {
        // Pins LIFECYCLE-DESCRIPTOR-17.
        String location = "test:/fake/web/" + KekropConfigDescriptorReader.RESOURCE_NAME;
        URL resource = fakeResourceUrl(location, "web.port.typo=int\n");

        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(resource)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageStartingWith("Malformed config descriptor '" + location + "': ");
    }

    @Test
    void anUnreadableDescriptorIsWrappedWithItsLocationAndTheIoExceptionAsCause()
            throws MalformedURLException {
        // Pins LIFECYCLE-DESCRIPTOR-17.
        String location = "test:/fake/broken/" + KekropConfigDescriptorReader.RESOURCE_NAME;
        URL resource = brokenResourceUrl(location);

        assertThatThrownBy(() -> KekropConfigDescriptorReader.load(classLoaderFor(resource)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessage("Failed to read config descriptor '" + location + "'.")
                .hasCauseInstanceOf(IOException.class);
    }
}
