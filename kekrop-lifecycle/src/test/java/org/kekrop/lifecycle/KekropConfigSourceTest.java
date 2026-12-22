package org.kekrop.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Oracle for {@link KekropConfigSource}: the shared, per-module-prefixed
 * config source every module's own loader can read through — exactly two sources, environment variable
 * before {@value KekropConfigSource#RESOURCE_NAME} file, plus the caller's own compiled-in default.
 * <p>
 * Precedence/name-mapping scenarios use {@link KekropConfigSource#forTesting} against hand-built
 * stand-ins, never the real, immutable process environment. {@link #loadReadsThePropertiesFileFromTheClasspath()}
 * and its siblings separately exercise the real classpath-loading half of {@link KekropConfigSource#load},
 * and the "explicit {@code environment} input" group exercises that same real classpath-loading
 * half against a caller-supplied environment map instead of the real process environment.
 */
class KekropConfigSourceTest {

    @NotNull
    private static Properties propertiesOf(@NotNull String key, @NotNull String value) {
        Properties properties = new Properties();
        properties.setProperty(key, value);
        return properties;
    }

    @Test
    // Pins LIFECYCLE-CONFIG-3.
    void readsTheFileEntryWhenNoEnvironmentOverrideIsPresent() {
        KekropConfigSource source =
                KekropConfigSource.forTesting(
                        propertiesOf("database.url", "jdbc:file-value"), Map.of(), "database");

        assertThat(source.get("url")).contains("jdbc:file-value");
    }

    @Test
    // Pins LIFECYCLE-CONFIG-2.
    void environmentOverridesTheFileEntry() {
        // A value present in both sources must resolve from the environment, never the file.
        KekropConfigSource source =
                KekropConfigSource.forTesting(
                        propertiesOf("database.password", "file-secret"),
                        Map.of("DATABASE_PASSWORD", "env-secret"),
                        "database");

        assertThat(source.get("password")).contains("env-secret");
    }

    @Test
    // Pins LIFECYCLE-CONFIG-4.
    void fallsBackToTheCallersOwnDefaultWhenNeitherSourceSuppliesAValue() {
        KekropConfigSource source =
                KekropConfigSource.forTesting(new Properties(), Map.of(), "web");

        assertThat(source.get("port")).isEmpty();
        assertThat(source.get("port", "8080")).isEqualTo("8080");
    }

    // --- resolveWithSource(...) ---

    @Test
    // Pins LIFECYCLE-CONFIG-5.
    void resolveWithSourceReportsEnvironmentWhenTheEnvironmentSuppliesTheValue() {
        KekropConfigSource source =
                KekropConfigSource.forTesting(
                        propertiesOf("database.password", "file-secret"),
                        Map.of("DATABASE_PASSWORD", "env-secret"),
                        "database");

        KekropConfigSource.Resolved resolved =
                source.resolveWithSource("password", "framework-default");

        assertThat(resolved.value()).isEqualTo("env-secret");
        assertThat(resolved.source()).isEqualTo(KekropConfigValueSource.ENVIRONMENT);
    }

    @Test
    // Pins LIFECYCLE-CONFIG-5.
    void resolveWithSourceReportsFileWhenOnlyTheFileSuppliesTheValue() {
        KekropConfigSource source =
                KekropConfigSource.forTesting(
                        propertiesOf("database.url", "jdbc:file-value"), Map.of(), "database");

        KekropConfigSource.Resolved resolved = source.resolveWithSource("url", "framework-default");

        assertThat(resolved.value()).isEqualTo("jdbc:file-value");
        assertThat(resolved.source()).isEqualTo(KekropConfigValueSource.FILE);
    }

    @Test
    // Pins LIFECYCLE-CONFIG-5.
    void resolveWithSourceReportsDefaultWhenNeitherSourceSuppliesAValue() {
        KekropConfigSource source =
                KekropConfigSource.forTesting(new Properties(), Map.of(), "web");

        KekropConfigSource.Resolved resolved = source.resolveWithSource("port", "8080");

        assertThat(resolved.value()).isEqualTo("8080");
        assertThat(resolved.source()).isEqualTo(KekropConfigValueSource.DEFAULT);
    }

    @Test
    // Pins LIFECYCLE-CONFIG-11.
    void mutatingTheCallersEnvironmentMapAfterConstructionDoesNotAffectAnAlreadyBuiltSource() {
        // The caller's own environment argument must be snapshotted, not held as a live reference,
        // since load(...) accepts it as a genuine parameter rather than always holding the
        // immutable System.getenv().
        Map<String, String> mutableEnvironment = new HashMap<>();
        mutableEnvironment.put("DATABASE_PASSWORD", "original-secret");
        KekropConfigSource source =
                KekropConfigSource.forTesting(new Properties(), mutableEnvironment, "database");

        mutableEnvironment.put("DATABASE_PASSWORD", "mutated-after-construction");

        assertThat(source.get("password")).contains("original-secret");
    }

    @Test
    // Pins LIFECYCLE-CONFIG-11.
    void mutatingTheCallersFilePropertiesAfterConstructionDoesNotAffectAnAlreadyBuiltSource() {
        // The same boundary as for the environment argument, applied to the other
        // caller-reachable argument this constructor accepts: forTesting's own fileProperties.
        Properties mutableFileProperties = propertiesOf("database.url", "jdbc:original-value");
        KekropConfigSource source =
                KekropConfigSource.forTesting(mutableFileProperties, Map.of(), "database");

        mutableFileProperties.setProperty("database.url", "jdbc:mutated-after-construction");

        assertThat(source.get("url")).contains("jdbc:original-value");
    }

    @Test
    void aNullValueInTheEnvironmentMapIsRejectedAtConstructionRatherThanSilentlyTreatedAsAbsent() {
        // Map.copyOf's null-rejection is a deliberate fail-fast choice, pinned here so it is
        // never mistaken for an accidental side effect.
        Map<String, String> environmentWithANullValue = new HashMap<>();
        environmentWithANullValue.put("DATABASE_PASSWORD", null);

        assertThatThrownBy(() ->
                        KekropConfigSource.forTesting(
                                new Properties(), environmentWithANullValue, "database"))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void aNullKeyInTheEnvironmentMapIsRejectedAtConstruction() {
        Map<String, String> environmentWithANullKey = new HashMap<>();
        environmentWithANullKey.put(null, "some-value");

        assertThatThrownBy(() ->
                        KekropConfigSource.forTesting(
                                new Properties(), environmentWithANullKey, "database"))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    // Pins LIFECYCLE-CONFIG-6.
    void differentPrefixesDoNotCollideOnTheSameFileKeySuffix() {
        Properties properties = new Properties();
        properties.setProperty("web.timeout", "web-value");
        properties.setProperty("database.timeout", "database-value");

        KekropConfigSource web = KekropConfigSource.forTesting(properties, Map.of(), "web");
        KekropConfigSource database =
                KekropConfigSource.forTesting(properties, Map.of(), "database");

        assertThat(web.get("timeout")).contains("web-value");
        assertThat(database.get("timeout")).contains("database-value");
    }

    @Test
    // Pins LIFECYCLE-CONFIG-7.
    void environmentVariableNameMapsDotsToUnderscoresUppercased() {
        assertThat(KekropConfigSource.environmentVariableName("database.password"))
                .isEqualTo("DATABASE_PASSWORD");
        assertThat(KekropConfigSource.environmentVariableName("web.some.nested.key"))
                .isEqualTo("WEB_SOME_NESTED_KEY");
    }

    @Test
    // Pins LIFECYCLE-CONFIG-7.
    void environmentVariableNameMapsHyphensToUnderscoresToo() {
        // A hyphen is not a valid POSIX shell variable character either, so it joins '.' in
        // the replaced set — database.table-name-prefix -> DATABASE_TABLE_NAME_PREFIX.
        assertThat(KekropConfigSource.environmentVariableName("database.table-name-prefix"))
                .isEqualTo("DATABASE_TABLE_NAME_PREFIX");
    }

    @Test
    // Pins LIFECYCLE-CONFIG-8.
    void environmentUnderTheNewUnderscoreNameOverridesAHyphenatedFileKey() {
        KekropConfigSource source =
                KekropConfigSource.forTesting(
                        propertiesOf("database.pool-size", "5"),
                        Map.of("DATABASE_POOL_SIZE", "10"),
                        "database");

        assertThat(source.get("pool-size")).contains("10");
    }

    @Test
    // Pins LIFECYCLE-CONFIG-8.
    void anEnvironmentEntryUnderTheOldHyphenatedNameIsNotConsulted() {
        // No fallback to the hyphenated variable name.
        KekropConfigSource source =
                KekropConfigSource.forTesting(
                        propertiesOf("database.pool-size", "5"),
                        Map.of("DATABASE_POOL-SIZE", "ignored"),
                        "database");

        assertThat(source.get("pool-size")).contains("5");
    }

    @Test
    // Pins LIFECYCLE-CONFIG-9.
    void collidingFileKeysUnderTheSamePrefixAreRefused() {
        Properties properties = new Properties();
        properties.setProperty("database.pool-size", "5");
        properties.setProperty("database.pool_size", "10");

        assertThatThrownBy(() -> KekropConfigSource.forTesting(properties, Map.of(), "database"))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("database.pool-size")
                .hasMessageContaining("database.pool_size")
                .hasMessageContaining("DATABASE_POOL_SIZE");
    }

    @Test
    // Pins LIFECYCLE-CONFIG-9.
    void collidingFileKeysAcrossDifferentPrefixesAreRefused() {
        // The whole file is checked at once - a cross-prefix pair collides exactly as readily as a
        // same-prefix one.
        Properties properties = new Properties();
        properties.setProperty("a-b.c", "one");
        properties.setProperty("a.b.c", "two");

        assertThatThrownBy(() -> KekropConfigSource.forTesting(properties, Map.of(), "a"))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("a-b.c")
                .hasMessageContaining("a.b.c")
                .hasMessageContaining("A_B_C");
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void rejectsANullPrefix() {
        assertThatThrownBy(() -> KekropConfigSource.forTesting(new Properties(), Map.of(), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("prefix");
    }

    @Test
    void rejectsABlankPrefix() {
        assertThatThrownBy(() -> KekropConfigSource.forTesting(new Properties(), Map.of(), "  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("prefix");
    }

    @Test
    @SuppressWarnings(
            "DataFlowIssue") // intentional null to a @NotNull parameter, asserting fail-fast
    // rejection
    void rejectsANullOrBlankKey() {
        KekropConfigSource source =
                KekropConfigSource.forTesting(new Properties(), Map.of(), "web");

        assertThatThrownBy(() -> source.get(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("key");
        assertThatThrownBy(() -> source.get(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("key");
    }

    @Test
    void loadReadsThePropertiesFileFromTheClasspath() {
        // src/test/resources/kekrop.properties carries this exact key, under a prefix distinctive
        // enough
        // that no real process environment variable could ever collide with its mapped name.
        KekropConfigSource source =
                KekropConfigSource.load(getClass().getClassLoader(), "kekropconfigsourcetest");

        assertThat(source.get("marker")).contains("loaded-from-classpath");
    }

    // --- The explicit `environment` input on load(...) ---

    @Test
    // Pins LIFECYCLE-CONFIG-13.
    void loadWithExplicitEnvironmentOverridesTheSameClasspathFixtureFile() {
        // Same fixture file (src/test/resources/kekrop.properties) both times: only the supplied
        // `environment` map differs, and that difference alone must change what get() returns —
        // proving
        // this overload genuinely isolates the environment rather than merely compiling against it.
        KekropConfigSource overridden =
                KekropConfigSource.load(
                        getClass().getClassLoader(),
                        "kekropconfigsourcetest",
                        Map.of("KEKROPCONFIGSOURCETEST_MARKER", "from-environment"));

        assertThat(overridden.get("marker")).contains("from-environment");
    }

    @Test
    // Pins LIFECYCLE-CONFIG-13.
    void loadWithExplicitEmptyEnvironmentReadsTheSameClasspathFixtureFileUnoverridden() {
        KekropConfigSource fileOnly =
                KekropConfigSource.load(
                        getClass().getClassLoader(), "kekropconfigsourcetest", Map.of());

        assertThat(fileOnly.get("marker")).contains("loaded-from-classpath");
    }

    @Test
    // Pins LIFECYCLE-CONFIG-13.
    void
            loadWithExplicitEnvironmentLogsTheOverrideCountAgainstTheSuppliedMapNotTheRealEnvironment() {
        CapturingLog log = new CapturingLog();

        KekropConfigSource.load(
                getClass().getClassLoader(),
                "kekropconfigsourcetest",
                Map.of("KEKROPCONFIGSOURCETEST_MARKER", "from-environment"));

        assertThat(log.infos).hasSize(1);
        assertThat(log.infos.getFirst())
                .contains("1 of this module's own value(s) overridden from the environment");
    }

    @Test
    // Intentional null argument: this test verifies the fail-fast guard rejects it.
    @SuppressWarnings("DataFlowIssue")
    void loadWithExplicitEnvironmentRejectsNullEnvironment() {
        assertThatThrownBy(() -> KekropConfigSource.load(getClass().getClassLoader(), "web", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("environment");
    }

    @Test
    // Pins LIFECYCLE-CLASSPATH-1.
    void loadToleratesAnAbsentPropertiesFileOnTheClasspath() throws Exception {
        // An empty class loader (no parent, no classpath entries):
        // getResourceAsStream(RESOURCE_NAME)
        // resolves to null, which must be tolerated, never thrown.
        try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
            KekropConfigSource source = KekropConfigSource.load(empty, "web");

            assertThat(source.get("port")).isEmpty();
        }
    }

    // --- The resolution line (logResolution) ---

    @Test
    // Pins LIFECYCLE-CLASSPATH-7.
    void logResolutionReportsFileFoundAndCountsOnlyThisPrefixesOwnOverriddenFileEntries() {
        Properties properties = new Properties();
        properties.setProperty("database.url", "jdbc:file-value");
        properties.setProperty("database.password", "file-secret");
        properties.setProperty("web.port", "8080");
        // Only DATABASE_PASSWORD is present — DATABASE_URL is not, and WEB_PORT belongs to a
        // different
        // prefix entirely, so neither may count toward "database"'s own overridden total.
        Map<String, String> environment = Map.of("DATABASE_PASSWORD", "env-secret");
        CapturingLog log = new CapturingLog();

        KekropConfigSource.logResolution(
                "database", true, "file:/fake/database/kekrop.properties", properties, environment);

        assertThat(log.infos).hasSize(1);
        assertThat(log.infos.getFirst())
                .contains("database")
                .contains(KekropConfigSource.RESOURCE_NAME)
                .contains("file:/fake/database/kekrop.properties")
                .contains("1 of this module's own value(s) overridden from the environment");
    }

    @Test
    // Pins LIFECYCLE-CLASSPATH-7.
    void logResolutionReportsZeroOverriddenWhenNoFileEntryHasAMatchingEnvironmentVariable() {
        Properties properties = propertiesOf("web.port", "8080");
        CapturingLog log = new CapturingLog();

        KekropConfigSource.logResolution(
                "web", true, "file:/fake/web/kekrop.properties", properties, Map.of());

        assertThat(log.infos).hasSize(1);
        assertThat(log.infos.getFirst())
                .contains("0 of this module's own value(s) overridden from the environment");
    }

    @Test
    // Pins LIFECYCLE-CLASSPATH-7.
    void logResolutionReportsNoFileFoundDistinctlyFromZeroOverridden() {
        // The two facts (file found vs. not, and the override count) must never be conflated: a
        // consumer
        // running with no file at all must be told there was no file, never a count of "0
        // overridden"
        // that reads as if a (empty) file had been read.
        CapturingLog log = new CapturingLog();

        KekropConfigSource.logResolution(
                "database", false, null, new Properties(), Map.of("DATABASE_URL", "x"));

        assertThat(log.infos).hasSize(1);
        assertThat(log.infos.getFirst())
                .contains("database")
                .contains("no")
                .contains(KekropConfigSource.RESOURCE_NAME)
                .doesNotContain("overridden");
    }

    @Test
    // Pins LIFECYCLE-CLASSPATH-7.
    void loadLogsTheFoundResolutionFromTheRealClasspath() {
        // The real fixture carries no environment-overridden key (its own prefix is deliberately
        // distinctive, see loadReadsThePropertiesFileFromTheClasspath), so this pins the "found"
        // line
        // with a zero override count end-to-end, through the real classpath-reading half of load().
        CapturingLog log = new CapturingLog();

        KekropConfigSource.load(getClass().getClassLoader(), "kekropconfigsourcetest");

        assertThat(log.infos).hasSize(1);
        assertThat(log.infos.getFirst())
                .contains("kekropconfigsourcetest")
                .contains(KekropConfigSource.RESOURCE_NAME)
                .contains("found")
                .contains("0 of this module's own value(s) overridden from the environment");
        // The line also names the location of the file actually read — dedicated coverage in
        // loadLogsTheLocationOfTheFileActuallyRead, which pins the exact hand-built location
        // string.
    }

    @Test
    // Pins LIFECYCLE-CLASSPATH-7.
    void loadLogsTheNotFoundResolutionOnAnEmptyClasspath() throws Exception {
        CapturingLog log = new CapturingLog();

        try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
            KekropConfigSource.load(empty, "web");
        }

        assertThat(log.infos).hasSize(1);
        assertThat(log.infos.getFirst())
                .contains("web")
                .contains("no")
                .contains(KekropConfigSource.RESOURCE_NAME)
                .doesNotContain("overridden");
    }

    @Test
    // Intentional null argument: this test verifies the fail-fast guard rejects it.
    @SuppressWarnings("DataFlowIssue")
    void loadRejectsNullClassLoader() {
        assertThatThrownBy(() -> KekropConfigSource.load(null, "web"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("classLoader");
    }

    /**
     * A class loader that reports a fixed, caller-supplied list of {@value KekropConfigSource#RESOURCE_NAME}
     * locations from {@link #getResources(String)} and delegates every other lookup — the technique the
     * one-file-rule tests below use to control exactly what {@link KekropConfigSource#load} sees, with no
     * real duplicate {@value KekropConfigSource#RESOURCE_NAME} file anywhere on this module's own test
     * classpath (mirroring {@code KekropModuleLoaderTest.SingleServiceClassLoader}'s isolation technique).
     */
    private static final class FixedResourcesClassLoader extends ClassLoader {
        @NotNull private final List<URL> resources;

        FixedResourcesClassLoader(@NotNull ClassLoader parent, @NotNull List<URL> resources) {
            super(parent);
            this.resources = resources;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            if (KekropConfigSource.RESOURCE_NAME.equals(name)) {
                return Collections.enumeration(resources);
            }
            return super.getResources(name);
        }
    }

    /**
     * Builds a {@code URL} backed by a hand-supplied {@link URLStreamHandler} so its content is served
     * straight from {@code content}, with no real file on disk and no dependency on a registered protocol
     * handler — {@link URL#of(URI, URLStreamHandler)} (the JDK 20+ replacement for the deprecated
     * {@code new URL(URL, String, URLStreamHandler)} constructor) bypasses the JVM-wide handler-factory
     * lookup entirely.
     */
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

    /**
     * Builds a {@code URL} whose stream throws on read, for the unreadable-file scenario below — the same
     * technique as {@link #fakeResourceUrl}, minus any real content to serve.
     */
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
                                throw new IOException("boom: simulated unreadable properties file");
                            }
                        };
                    }
                });
    }

    @Test
    // Pins LIFECYCLE-CLASSPATH-6.
    void loadWrapsAnUnreadablePropertiesFileAsALifecycleException() throws Exception {
        FixedResourcesClassLoader brokenLoader =
                new FixedResourcesClassLoader(
                        getClass().getClassLoader(),
                        List.of(
                                brokenResourceUrl(
                                        "test:/broken/" + KekropConfigSource.RESOURCE_NAME)));

        assertThatThrownBy(() -> KekropConfigSource.load(brokenLoader, "web"))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(KekropConfigSource.RESOURCE_NAME)
                .hasCauseInstanceOf(IOException.class);
    }

    // --- The one-file rule: refuse more than one distinct classpath location ---

    @Test
    // Pins LIFECYCLE-CLASSPATH-2.
    void loadRefusesMoreThanOneDistinctClasspathLocation() throws Exception {
        URL first =
                fakeResourceUrl("test:/fake/location-one/" + KekropConfigSource.RESOURCE_NAME, "");
        URL second =
                fakeResourceUrl("test:/fake/location-two/" + KekropConfigSource.RESOURCE_NAME, "");
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(getClass().getClassLoader(), List.of(first, second));

        assertThatThrownBy(() -> KekropConfigSource.load(classLoader, "web"))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("test:/fake/location-one/" + KekropConfigSource.RESOURCE_NAME)
                .hasMessageContaining(
                        "test:/fake/location-two/" + KekropConfigSource.RESOURCE_NAME);
    }

    @Test
    // Pins LIFECYCLE-CLASSPATH-3.
    void loadTreatsTheSameLocationReportedTwiceAsOneFile() throws Exception {
        // Two Enumeration entries pointing at the identical URL - one directory or jar on the
        // classpath
        // twice - must be tolerated as one file, never refused as a collision.
        URL location =
                fakeResourceUrl(
                        "test:/fake/location/" + KekropConfigSource.RESOURCE_NAME, "web.port=9090");
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(
                        getClass().getClassLoader(), List.of(location, location));

        KekropConfigSource source = KekropConfigSource.load(classLoader, "web");

        assertThat(source.get("port")).contains("9090");
    }

    @Test
    // Pins LIFECYCLE-CLASSPATH-4.
    void loadNoLongerRefusesTheIdenticalFileReportedTwiceUnderADifferentlyCasedPath(
            @TempDir Path tempDir) throws Exception {
        // A real file reported under two differently-cased paths (for example one build step
        // resolving an
        // absolute path as "C:\...", another as "c:\...") is one file: canonicalisation applies
        // only to file: and
        // jar:file: locations, via Path#toRealPath(), and a blanket case-fold would be wrong on a
        // case-sensitive
        // filesystem, where two differently-cased paths are two files (LIFECYCLE-CLASSPATH-4).
        Path file = tempDir.resolve(KekropConfigSource.RESOURCE_NAME);
        Files.writeString(file, "web.port=9090\n");
        URL sameCaseUrl = file.toUri().toURL();
        String differentCaseExternalForm = flipAsciiCase(sameCaseUrl.toExternalForm());
        // Case-insensitive-filesystem probe only (Windows, default macOS): on a case-sensitive one
        // (this
        // project's own Linux CI image) the differently-cased path does not resolve to any file at
        // all.
        Assumptions.assumeTrue(
                Files.exists(Path.of(URI.create(differentCaseExternalForm))),
                "Case-insensitive-filesystem probe only: the differently-cased path does not resolve here.");
        URL differentCaseUrl = URI.create(differentCaseExternalForm).toURL();
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(
                        getClass().getClassLoader(), List.of(sameCaseUrl, differentCaseUrl));

        KekropConfigSource source = KekropConfigSource.load(classLoader, "web");

        assertThat(source.get("port")).contains("9090");
    }

    @Test
    // Pins LIFECYCLE-CLASSPATH-1.
    void loadTreatsAbsentLocationsAsToleratedUnchanged() throws Exception {
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(getClass().getClassLoader(), List.of());

        KekropConfigSource source = KekropConfigSource.load(classLoader, "web");

        assertThat(source.get("port")).isEmpty();
    }

    @Test
    void loadLogsTheLocationOfTheFileActuallyRead() throws Exception {
        String location = "test:/fake/location/" + KekropConfigSource.RESOURCE_NAME;
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(
                        getClass().getClassLoader(),
                        List.of(fakeResourceUrl(location, "web.port=9090")));
        CapturingLog log = new CapturingLog();

        KekropConfigSource.load(classLoader, "web");

        assertThat(log.infos).hasSize(1);
        assertThat(log.infos.getFirst()).contains(location);
    }

    // --- Real-file canonicalization ---

    /**
     * Flips the case of every ASCII letter in {@code text} — used below to build a differently-cased
     * spelling of a real {@code file:} URL. Non-letter characters (the {@code :}, {@code /}, {@code .}
     * punctuation a URL is mostly made of) pass through unchanged.
     */
    @NotNull
    private static String flipAsciiCase(@NotNull String text) {
        StringBuilder flipped = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isUpperCase(c)) {
                flipped.append(Character.toLowerCase(c));
            } else if (Character.isLowerCase(c)) {
                flipped.append(Character.toUpperCase(c));
            } else {
                flipped.append(c);
            }
        }
        return flipped.toString();
    }

    @Test
    // Pins LIFECYCLE-CLASSPATH-4.
    void loadDedupesTheSameRealFileReachedViaADifferentlyCasedPath(@TempDir Path tempDir)
            throws Exception {
        // A real-file replacement for a "test:" URL probe: only file:/jar:file: locations are
        // canonicalized, so a "test:" URL is never case-folded. This exercises the real file:
        // canonicalization path with two genuinely different-case spellings of the identical
        // on-disk file.
        Path file = tempDir.resolve(KekropConfigSource.RESOURCE_NAME);
        Files.writeString(file, "web.port=9090\n");
        URL sameCaseUrl = file.toUri().toURL();
        String differentCaseExternalForm = flipAsciiCase(sameCaseUrl.toExternalForm());
        // Meaningful only on a case-insensitive filesystem (Windows, default macOS): on a
        // case-sensitive
        // one (this project's own Linux CI image) the differently-cased path simply does not
        // resolve to
        // any file at all, so this probe skips rather than asserting something the filesystem
        // cannot
        // support - precedent: IndexContractTest/SchemaIntrospectionIndexIT's own Assumptions
        // usage.
        Assumptions.assumeTrue(
                Files.exists(Path.of(URI.create(differentCaseExternalForm))),
                "Case-insensitive-filesystem probe only: the differently-cased path does not resolve here.");
        URL differentCaseUrl = URI.create(differentCaseExternalForm).toURL();
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(
                        getClass().getClassLoader(), List.of(sameCaseUrl, differentCaseUrl));

        KekropConfigSource source = KekropConfigSource.load(classLoader, "web");

        assertThat(source.get("port")).contains("9090");
    }

    @Test
    // Pins LIFECYCLE-CLASSPATH-5.
    void loadRefusesTwoGenuinelyDifferentRealFiles(@TempDir Path tempDir) throws Exception {
        Path firstDirectory = Files.createDirectory(tempDir.resolve("first"));
        Path secondDirectory = Files.createDirectory(tempDir.resolve("second"));
        Path firstFile = firstDirectory.resolve(KekropConfigSource.RESOURCE_NAME);
        Path secondFile = secondDirectory.resolve(KekropConfigSource.RESOURCE_NAME);
        Files.writeString(firstFile, "web.port=1\n");
        Files.writeString(secondFile, "web.port=2\n");
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(
                        getClass().getClassLoader(),
                        List.of(firstFile.toUri().toURL(), secondFile.toUri().toURL()));

        assertThatThrownBy(() -> KekropConfigSource.load(classLoader, "web"))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(firstFile.toRealPath().toUri().toString())
                .hasMessageContaining(secondFile.toRealPath().toUri().toString());
    }

    // --- Classpath resolution details (environment-only, refusal wording, canonical forms, log
    // wording) ---

    @Test
    void aClasspathWithNoFileStillResolvesFromTheEnvironment() throws Exception {
        // Pins LIFECYCLE-CLASSPATH-1: an application supplying every value through the environment
        // needs no file.
        try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
            KekropConfigSource source =
                    KekropConfigSource.load(empty, "web", Map.of("WEB_PORT", "9000"));

            assertThat(source.get("port")).contains("9000");
            assertThat(source.get("timeout")).isEmpty();
        }
    }

    @Test
    void
            theRefusalListsLocationsInFirstSeenOrderAndSaysToKeepOneFileAndOverrideThroughTheEnvironment()
                    throws Exception {
        // Pins LIFECYCLE-CLASSPATH-2 (the advice in the message) and the deterministic first-seen
        // order of
        // LIFECYCLE-CLASSPATH-8.
        URL first =
                fakeResourceUrl("test:/fake/location-one/" + KekropConfigSource.RESOURCE_NAME, "");
        URL second =
                fakeResourceUrl("test:/fake/location-two/" + KekropConfigSource.RESOURCE_NAME, "");
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(getClass().getClassLoader(), List.of(first, second));

        assertThatThrownBy(() -> KekropConfigSource.load(classLoader, "web"))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageMatching("(?s).*location-one.*location-two.*")
                .hasMessageContaining("Keep exactly one '" + KekropConfigSource.RESOURCE_NAME + "'")
                .hasMessageContaining("override values through environment variables");
    }

    @Test
    void theStartupLineNamesTheCanonicalFormOfTheFileThatWasRead(@TempDir Path tempDir)
            throws Exception {
        // Pins LIFECYCLE-CLASSPATH-5 (the canonical form is also what the startup log names).
        Path file =
                Files.writeString(
                        tempDir.resolve(KekropConfigSource.RESOURCE_NAME), "web.port=1\n");
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(
                        getClass().getClassLoader(), List.of(file.toUri().toURL()));
        CapturingLog log = new CapturingLog();

        KekropConfigSource.load(classLoader, "web");

        assertThat(log.infos).hasSize(1);
        assertThat(log.infos.getFirst()).contains(file.toRealPath().toUri().toString());
    }

    /** Writes a jar holding the given entries (name to text). */
    private static void writeJar(@NotNull Path jar, @NotNull Map<String, String> entries)
            throws IOException {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey()));
                out.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
    }

    @Test
    void aJarLocationIsCanonicalizedOnItsJarFilePathAlone(@TempDir Path tempDir) throws Exception {
        // Pins LIFECYCLE-CLASSPATH-8 (jar:file:...!/entry): the same jar spelled through a dot-dot
        // segment is
        // one location, so the load is not refused. Jar caching is switched off for the read so the
        // jar file
        // is not left open (an open jar blocks the temp directory cleanup on Windows).
        Path jar = tempDir.resolve("app.jar");
        writeJar(jar, Map.of(KekropConfigSource.RESOURCE_NAME, "web.port=7\n"));
        Files.createDirectory(tempDir.resolve("sub"));
        URL plain =
                URI.create("jar:" + jar.toUri() + "!/" + KekropConfigSource.RESOURCE_NAME).toURL();
        URL dotted =
                URI.create(
                                "jar:"
                                        + tempDir.toUri()
                                        + "sub/../app.jar!/"
                                        + KekropConfigSource.RESOURCE_NAME)
                        .toURL();
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(getClass().getClassLoader(), List.of(plain, dotted));
        boolean cachingBefore = URLConnection.getDefaultUseCaches("jar");
        URLConnection.setDefaultUseCaches("jar", false);
        try {
            KekropConfigSource source = KekropConfigSource.load(classLoader, "web");

            assertThat(source.get("port")).contains("7");
        } finally {
            URLConnection.setDefaultUseCaches("jar", cachingBefore);
        }
    }

    @Test
    void twoEntriesOfOneJarAreTwoLocationsBecauseTheEntrySuffixIsKeptVerbatim(@TempDir Path tempDir)
            throws Exception {
        // Pins LIFECYCLE-CLASSPATH-8: only the jar file's path is canonicalized; the entry name is
        // kept as is.
        Path jar = tempDir.resolve("app.jar");
        writeJar(
                jar,
                Map.of(
                        "one/" + KekropConfigSource.RESOURCE_NAME,
                        "web.port=1\n",
                        "two/" + KekropConfigSource.RESOURCE_NAME,
                        "web.port=2\n"));
        URL one =
                URI.create("jar:" + jar.toUri() + "!/one/" + KekropConfigSource.RESOURCE_NAME)
                        .toURL();
        URL two =
                URI.create("jar:" + jar.toUri() + "!/two/" + KekropConfigSource.RESOURCE_NAME)
                        .toURL();
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(getClass().getClassLoader(), List.of(one, two));

        assertThatThrownBy(() -> KekropConfigSource.load(classLoader, "web"))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("!/one/" + KekropConfigSource.RESOURCE_NAME)
                .hasMessageContaining("!/two/" + KekropConfigSource.RESOURCE_NAME);
    }

    @Test
    void aLocationThatCannotBeCanonicalizedFallsBackToItsExternalFormInsteadOfThrowing(
            @TempDir Path tempDir) throws Exception {
        // Pins LIFECYCLE-CLASSPATH-8: canonicalization never throws. A file: URL naming no file
        // cannot be
        // resolved to a real path, so the same URL reported twice still dedupes by its external
        // form and the
        // failure is the read of the one location (CLASSPATH-6), not a refusal and not a raw path
        // exception.
        URL missing =
                tempDir.resolve("missing")
                        .resolve(KekropConfigSource.RESOURCE_NAME)
                        .toUri()
                        .toURL();
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(
                        getClass().getClassLoader(), List.of(missing, missing));

        assertThatThrownBy(() -> KekropConfigSource.load(classLoader, "web"))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("Failed to read")
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    void theFoundAndNotFoundLinesHaveTheFixedWordingAndAnEnvironmentOnlyValueIsNotCounted() {
        // Pins LIFECYCLE-CLASSPATH-15.
        CapturingLog found = new CapturingLog();
        KekropConfigSource.logResolution(
                "web",
                true,
                "test:/loc/kekrop.properties",
                propertiesOf("web.port", "1"),
                Map.of("WEB_PORT", "2"));
        CapturingLog notFound = new CapturingLog();
        KekropConfigSource.logResolution("web", false, null, new Properties(), Map.of());
        CapturingLog environmentOnly = new CapturingLog();
        KekropConfigSource.logResolution(
                "web",
                true,
                "test:/loc/kekrop.properties",
                new Properties(),
                Map.of("WEB_PORT", "2"));

        assertThat(found.infos)
                .containsExactly(
                        "config[web]: 'kekrop.properties' found on the classpath at "
                                + "test:/loc/kekrop.properties, 1 of this module's own value(s) overridden from the environment.");
        assertThat(notFound.infos)
                .containsExactly(
                        "config[web]: no 'kekrop.properties' on the classpath; "
                                + "this module resolves from the environment and its own defaults only.");
        assertThat(environmentOnly.infos.getFirst())
                .contains(", 0 of this module's own value(s) overridden from the environment.");
    }

    @Test
    void aFailedClasspathEnumerationIsWrappedNamingTheResource() {
        // Pins LIFECYCLE-CLASSPATH-15 (the IOException while enumerating).
        ClassLoader failing =
                new ClassLoader(getClass().getClassLoader()) {
                    @Override
                    public Enumeration<URL> getResources(String name) throws IOException {
                        throw new IOException("enumeration boom");
                    }
                };

        assertThatThrownBy(() -> KekropConfigSource.load(failing, "web"))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(KekropConfigSource.RESOURCE_NAME)
                .hasCauseInstanceOf(IOException.class);
    }

    // --- The overloads, the production factory and the one constructor every entry point goes
    // through ---

    @Test
    void theShorterLoadOverloadsResolveAgainstTheRealProcessEnvironment() throws Exception {
        // Pins LIFECYCLE-CONFIG-15: both
        // convenience overloads delegate with System.getenv(). Needs a process variable shaped
        // PREFIX_KEY.
        Optional<Map.Entry<String, String>> real =
                System.getenv().entrySet().stream()
                        .filter(entry -> entry.getKey().matches("[A-Z][A-Z0-9]*_[A-Z0-9_]+"))
                        .findFirst();
        Assumptions.assumeTrue(
                real.isPresent(), "No process environment variable shaped PREFIX_KEY here.");
        String name = real.orElseThrow().getKey();
        String value = real.orElseThrow().getValue();
        String prefix = name.substring(0, name.indexOf('_')).toLowerCase(Locale.ROOT);
        String key = name.substring(name.indexOf('_') + 1).toLowerCase(Locale.ROOT);

        try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
            assertThat(KekropConfigSource.load(empty, prefix).get(key)).contains(value);
            assertThat(KekropConfigSource.load(empty, prefix).get(key)).contains(value);
        }
    }

    @Test
    void fromLoadedPropertiesResolvesWithTheSamePrecedenceAsTheOtherEntryPoints() {
        // Pins LIFECYCLE-CONFIG-22: the production factory over already-loaded properties.
        Properties properties = propertiesOf("database.url", "from-file");

        KekropConfigSource.Resolved fromEnvironment =
                KekropConfigSource.fromLoadedProperties(
                                properties, Map.of("DATABASE_URL", "from-environment"), "database")
                        .resolveWithSource("url", "from-default");
        KekropConfigSource.Resolved fromFile =
                KekropConfigSource.fromLoadedProperties(properties, Map.of(), "database")
                        .resolveWithSource("url", "from-default");

        assertThat(fromEnvironment)
                .isEqualTo(
                        new KekropConfigSource.Resolved(
                                "from-environment", KekropConfigValueSource.ENVIRONMENT));
        assertThat(fromFile)
                .isEqualTo(
                        new KekropConfigSource.Resolved("from-file", KekropConfigValueSource.FILE));
    }

    @Test
    void theCollisionCheckAppliesToTheProductionFactoryAndToARealClasspathFileAlike(
            @TempDir Path tempDir) throws Exception {
        // Pins LIFECYCLE-CONFIG-23: forTesting is covered by the CONFIG-9 tests; the other two
        // entry points
        // end in the same constructor.
        Properties colliding = new Properties();
        colliding.setProperty("a-b.c", "one");
        colliding.setProperty("a.b.c", "two");
        Path file =
                Files.writeString(
                        tempDir.resolve(KekropConfigSource.RESOURCE_NAME), "a-b.c=1\na.b.c=2\n");
        FixedResourcesClassLoader classLoader =
                new FixedResourcesClassLoader(
                        getClass().getClassLoader(), List.of(file.toUri().toURL()));

        assertThatThrownBy(() -> KekropConfigSource.fromLoadedProperties(colliding, Map.of(), "a"))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("A_B_C");
        assertThatThrownBy(() -> KekropConfigSource.load(classLoader, "a", Map.of()))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("A_B_C");
    }
}
