package org.kekrop.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Oracle for {@link KekropConfigStartupLog}: the startup log of every
 * declared config key's effective value and source, grouped by module, secrets masked, plus the
 * unknown-file-key warning.
 * <p>
 * Every scenario drives the fully-testable
 * {@link KekropConfigStartupLog#log(List, Properties, Map)} overload directly,
 * against hand-built descriptors/properties/environment — never the classpath or the real process
 * environment, the identical seam {@link KekropConfigSourceTest} already relies on for
 * {@link KekropConfigSource#logResolution}.
 */
class KekropConfigStartupLogTest {

    private static final KekropConfigKeyDescriptor WEB_PORT =
            new KekropConfigKeyDescriptor(
                    "web.port", "int", "8080", "The HTTP port to listen on.", false);
    private static final KekropConfigKeyDescriptor DATABASE_PASSWORD =
            new KekropConfigKeyDescriptor(
                    "database.password", "String", "", "The database password.", true);

    @Test
    // Pins LIFECYCLE-CONFIGLOG-2.
    void logsTheDefaultWhenNeitherTheEnvironmentNorTheFileSuppliesAValue() {
        CapturingLog log = new CapturingLog();

        KekropConfigStartupLog.log(List.of(WEB_PORT), new Properties(), Map.of());

        assertThat(log.infos).containsExactly("config[web]: web.port = 8080 (default)");
    }

    @Test
    // Pins LIFECYCLE-CONFIGLOG-2.
    void logsTheFileValueAndSourceWhenTheFileSuppliesIt() {
        CapturingLog log = new CapturingLog();
        Properties fileProperties = new Properties();
        fileProperties.setProperty("web.port", "9090");

        KekropConfigStartupLog.log(List.of(WEB_PORT), fileProperties, Map.of());

        assertThat(log.infos)
                .containsExactly(
                        "config[web]: web.port = 9090 (" + KekropConfigSource.RESOURCE_NAME + ")");
    }

    @Test
    // Pins LIFECYCLE-CONFIGLOG-2.
    void logsTheEnvironmentValueAndSourceWhenTheEnvironmentSuppliesIt() {
        CapturingLog log = new CapturingLog();
        Properties fileProperties = new Properties();
        fileProperties.setProperty("web.port", "9090");

        KekropConfigStartupLog.log(List.of(WEB_PORT), fileProperties, Map.of("WEB_PORT", "7070"));

        assertThat(log.infos).containsExactly("config[web]: web.port = 7070 (environment)");
    }

    @Test
    // Pins LIFECYCLE-CONFIGLOG-3.
    void aSecretKeysValueIsMaskedButItsSourceIsStillShown() {
        CapturingLog log = new CapturingLog();

        KekropConfigStartupLog.log(
                List.of(DATABASE_PASSWORD),
                new Properties(),
                Map.of("DATABASE_PASSWORD", "super-secret"));

        assertThat(log.infos)
                .containsExactly("config[database]: database.password = **** (environment)");
        assertThat(log.infos.getFirst()).doesNotContain("super-secret");
    }

    @Test
    // Pins LIFECYCLE-CONFIGLOG-4.
    void keysAreGroupedByModuleAndSortedWithinEachGroup() {
        CapturingLog log = new CapturingLog();
        KekropConfigKeyDescriptor webAccessLog =
                new KekropConfigKeyDescriptor(
                        "web.access-log-enabled", "boolean", "false", "Access log.", false);

        KekropConfigStartupLog.log(
                List.of(WEB_PORT, DATABASE_PASSWORD, webAccessLog), new Properties(), Map.of());

        assertThat(log.infos)
                .containsExactly(
                        "config[database]: database.password = **** (default)",
                        "config[web]: web.access-log-enabled = false (default)",
                        "config[web]: web.port = 8080 (default)");
    }

    @Test
    // Pins LIFECYCLE-CONFIGLOG-5.
    void aFileKeyDeclaredByNoDescriptorIsWarnedAboutWithoutFailing() {
        CapturingLog log = new CapturingLog();
        Properties fileProperties = new Properties();
        fileProperties.setProperty("web.port", "9090");
        fileProperties.setProperty("web.unknown-key", "typo-value");

        KekropConfigStartupLog.log(List.of(WEB_PORT), fileProperties, Map.of());

        assertThat(log.warns)
                .containsExactly(
                        "config: unknown key 'web.unknown-key' in "
                                + KekropConfigSource.RESOURCE_NAME
                                + " - declared by no module (typo?).");
    }

    @Test
    // Pins LIFECYCLE-CONFIGLOG-5.
    void noWarningForAFileKeyDeclaredByADescriptor() {
        CapturingLog log = new CapturingLog();
        Properties fileProperties = new Properties();
        fileProperties.setProperty("web.port", "9090");

        KekropConfigStartupLog.log(List.of(WEB_PORT), fileProperties, Map.of());

        assertThat(log.warns).isEmpty();
    }

    @Test
    // Pins LIFECYCLE-CONFIGLOG-5.
    void noWarningForAnUnrelatedEnvironmentVariable() {
        // The environment is never scanned for an "unknown" entry - it holds unrelated variables
        // (PATH, HOME, ...) no descriptor could ever enumerate in advance.
        CapturingLog log = new CapturingLog();

        KekropConfigStartupLog.log(
                List.of(WEB_PORT),
                new Properties(),
                Map.of("PATH", "/usr/bin", "SOME_UNRELATED_VARIABLE", "value"));

        assertThat(log.warns).isEmpty();
    }

    @Test
    // Pins LIFECYCLE-CONFIGLOG-6.
    void emptyDescriptorsAndEmptyFilePropertiesLogNothing() {
        CapturingLog log = new CapturingLog();

        KekropConfigStartupLog.log(List.of(), new Properties(), Map.of());

        assertThat(log.infos).isEmpty();
        assertThat(log.warns).isEmpty();
    }

    // --- The classpath-reading overload: what the settings step reads and what it refuses ---

    /** A class loader serving fixed URLs for the named resources and delegating every other name. */
    private static final class ResourcesClassLoader extends ClassLoader {
        @NotNull private final Map<String, List<URL>> resources;

        ResourcesClassLoader(
                @NotNull ClassLoader parent, @NotNull Map<String, List<URL>> resources) {
            super(parent);
            this.resources = resources;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            List<URL> own = resources.get(name);
            return own != null ? Collections.enumeration(own) : super.getResources(name);
        }
    }

    @NotNull
    private static URL fileUrl(
            @NotNull Path directory, @NotNull String name, @NotNull String content)
            throws IOException {
        return Files.writeString(directory.resolve(name), content).toUri().toURL();
    }

    /** A loader whose only descriptors and only kekrop.properties files are the given ones. */
    @NotNull
    private static ClassLoader loaderFor(
            @NotNull List<URL> descriptors, @NotNull List<URL> propertyFiles) {
        Map<String, List<URL>> resources = new HashMap<>();
        resources.put(KekropConfigDescriptorReader.RESOURCE_NAME, descriptors);
        resources.put(KekropConfigSource.RESOURCE_NAME, propertyFiles);
        return new ResourcesClassLoader(
                KekropConfigStartupLogTest.class.getClassLoader(), resources);
    }

    private static final String WEB_PORT_DESCRIPTOR =
            """
            web.port.type=int
            web.port.default=8080
            web.port.description=The HTTP port.
            web.port.secret=false
            """;

    @Test
    void theSettingsStepReadsTheDescriptorAndTheClasspathFileAndLogsTheEffectiveValues(
            @TempDir Path tempDir) throws IOException {
        // Pins LIFECYCLE-CONFIGLOG-7: the settings step reads kekrop.properties the way
        // KekropConfigSource.load
        // does. The prefix is distinctive so no real process variable can override it.
        URL descriptor =
                fileUrl(
                        tempDir,
                        "descriptor.properties",
                        """
                        kekroplog.marker.type=String
                        kekroplog.marker.default=none
                        kekroplog.marker.description=A marker.
                        kekroplog.marker.secret=false
                        """);
        URL properties = fileUrl(tempDir, "kekrop.properties", "kekroplog.marker=from-file\n");
        CapturingLog log = new CapturingLog();

        KekropConfigStartupLog.log(loaderFor(List.of(descriptor), List.of(properties)));

        assertThat(log.infos)
                .containsExactly(
                        "config[kekroplog]: kekroplog.marker = from-file ("
                                + KekropConfigSource.RESOURCE_NAME
                                + ")");
        assertThat(log.warns).isEmpty();
    }

    @Test
    void aMalformedDescriptorFailsTheSettingsStep(@TempDir Path tempDir) throws IOException {
        // Pins LIFECYCLE-CONFIGLOG-7 (descriptor checks, LIFECYCLE-DESCRIPTOR-5).
        URL descriptor = fileUrl(tempDir, "descriptor.properties", "web.port.typo=int\n");

        assertThatThrownBy(
                        () -> KekropConfigStartupLog.log(loaderFor(List.of(descriptor), List.of())))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("web.port.typo");
    }

    @Test
    void aKeyDeclaredByTwoDescriptorsFailsTheSettingsStep(@TempDir Path tempDir)
            throws IOException {
        // Pins LIFECYCLE-CONFIGLOG-7 (LIFECYCLE-DESCRIPTOR-6).
        URL first = fileUrl(tempDir, "descriptor-one.properties", WEB_PORT_DESCRIPTOR);
        URL second = fileUrl(tempDir, "descriptor-two.properties", WEB_PORT_DESCRIPTOR);

        assertThatThrownBy(() ->
                        KekropConfigStartupLog.log(loaderFor(List.of(first, second), List.of())))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("web.port");
    }

    @Test
    void moreThanOneKekropPropertiesFailsTheSettingsStepEvenWithNoDescriptor(@TempDir Path tempDir)
            throws IOException {
        // Pins LIFECYCLE-CONFIGLOG-7 (LIFECYCLE-CLASSPATH-2): the one-file refusal runs regardless
        // of descriptors.
        URL first = fileUrl(tempDir, "one-kekrop.properties", "web.port=1\n");
        URL second = fileUrl(tempDir, "two-kekrop.properties", "web.port=2\n");

        assertThatThrownBy(() ->
                        KekropConfigStartupLog.log(loaderFor(List.of(), List.of(first, second))))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("More than one");
    }

    @Test
    void collidingFileKeysFailTheSettingsStepWhenAtLeastOneDescriptorIsDeclared(
            @TempDir Path tempDir) throws IOException {
        // Pins LIFECYCLE-CONFIGLOG-7 (LIFECYCLE-CONFIG-9): a source is built per declared prefix
        // over the
        // already-loaded properties, which runs the collision check.
        URL descriptor = fileUrl(tempDir, "descriptor.properties", WEB_PORT_DESCRIPTOR);
        URL properties = fileUrl(tempDir, "kekrop.properties", "a-b.c=1\na.b.c=2\n");

        assertThatThrownBy(() ->
                        KekropConfigStartupLog.log(
                                loaderFor(List.of(descriptor), List.of(properties))))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("A_B_C");
    }

    @Test
    void collidingFileKeysAreNotCheckedWhenNoDescriptorIsDeclared(@TempDir Path tempDir)
            throws IOException {
        // Pins LIFECYCLE-CONFIGLOG-7 as the code behaves today: with no declared prefix no source
        // is built, so
        // the collision check does not run in the settings step (the keys are only reported as
        // unknown).
        URL properties = fileUrl(tempDir, "kekrop.properties", "a-b.c=1\na.b.c=2\n");
        CapturingLog log = new CapturingLog();

        assertThatCode(() -> KekropConfigStartupLog.log(loaderFor(List.of(), List.of(properties))))
                .doesNotThrowAnyException();

        assertThat(log.warns).hasSize(2);
    }

    @Test
    void theOutputIsTheSameWhateverTheDescriptorDiscoveryOrder() {
        // Pins LIFECYCLE-CONFIGLOG-4: deterministic whatever the discovery order.
        KekropConfigKeyDescriptor webAccessLog =
                new KekropConfigKeyDescriptor(
                        "web.access-log-enabled", "boolean", "false", "Access log.", false);
        CapturingLog forward = new CapturingLog();
        KekropConfigStartupLog.log(
                List.of(WEB_PORT, DATABASE_PASSWORD, webAccessLog), new Properties(), Map.of());
        CapturingLog backward = new CapturingLog();
        KekropConfigStartupLog.log(
                List.of(webAccessLog, DATABASE_PASSWORD, WEB_PORT), new Properties(), Map.of());

        assertThat(backward.infos).isEqualTo(forward.infos);
    }
}
