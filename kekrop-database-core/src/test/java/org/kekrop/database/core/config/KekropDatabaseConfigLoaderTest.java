package org.kekrop.database.core.config;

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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.lifecycle.KekropConfigSource;

// Pins DATABASE-CORE-CONFIG-7, DATABASE-CORE-CONFIG-8, DATABASE-CORE-CONFIG-9,
// DATABASE-CORE-CONFIG-10.
/**
 * Bucket-A contract oracle for {@link KekropDatabaseConfigLoader}, pinning the planning
 * outcome: required {@code url}, the {@code name}/{@code table-name-prefix}/{@code pool-size}
 * defaults, and the missing-key / unparseable-pool-size fail-fast messages. The defaulting/validation
 * matrix runs through the package-private {@link KekropDatabaseConfigLoader#fromProperties} test seam;
 * {@link KekropDatabaseConfigLoader#load} is additionally covered against a real file on disk.
 *
 * <p>{@code tryLoad}/{@code tryFromConfigSource} are covered separately
 * below, against a synthetic classpath resource. Every case that reads through {@code tryLoad} passes
 * an explicit environment map — {@code KekropConfigSource#forTesting} is
 * package-private to {@code kekrop-lifecycle} and unreachable from here, so the file-serving
 * classloader alone cannot neutralize the environment half of {@code KekropConfigSource}'s two
 * sources; without an explicit environment, a real {@code DATABASE_URL} (or similarly named) variable
 * on the machine running the build could silently change what these tests observe. An empty map
 * ({@link Map#of}) reproduces "no override present" deterministically; a non-empty one exercises the
 * environment-over-file precedence itself (below).
 */
@DisplayName("KekropDatabaseConfigLoader contract")
class KekropDatabaseConfigLoaderTest {

    @Test
    @DisplayName("fromProperties() reads every key when all are present")
    void fromPropertiesReadsEveryKeyWhenAllArePresent() {
        Properties properties = new Properties();
        properties.setProperty("url", "jdbc:postgresql://localhost/app");
        properties.setProperty("user", "alice");
        properties.setProperty("password", "secret");
        properties.setProperty("dialect", "postgres");
        properties.setProperty("name", "primary");
        properties.setProperty("table-name-prefix", "app_");
        properties.setProperty("pool-size", "7");
        properties.setProperty("schema-drop-orphans", "false");
        properties.setProperty("schema-changes", "auto");

        KekropDatabaseConfig config = KekropDatabaseConfigLoader.fromProperties(properties);

        assertThat(config.url()).isEqualTo("jdbc:postgresql://localhost/app");
        assertThat(config.user()).isEqualTo("alice");
        assertThat(config.password()).isEqualTo("secret");
        assertThat(config.dialect()).isEqualTo("postgres");
        assertThat(config.name()).isEqualTo("primary");
        assertThat(config.tableNamePrefix()).isEqualTo("app_");
        assertThat(config.poolSize()).isEqualTo(7);
        assertThat(config.schemaDropOrphans()).isFalse();
        assertThat(config.schemaChanges()).isEqualTo(SchemaChangesMode.AUTO);
    }

    @Test
    @DisplayName(
            "fromProperties() applies the documented defaults for every optional key except "
                    + "url/user/password/dialect")
    void fromPropertiesAppliesDocumentedDefaults() {
        Properties properties = new Properties();
        properties.setProperty("url", "jdbc:postgresql://localhost/app");

        KekropDatabaseConfig config = KekropDatabaseConfigLoader.fromProperties(properties);

        assertThat(config.user()).isNull();
        assertThat(config.password()).isNull();
        assertThat(config.dialect()).isNull();
        assertThat(config.name()).isEqualTo(KekropDatabaseConfig.DEFAULT_NAME);
        assertThat(config.tableNamePrefix())
                .isEqualTo(KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX);
        assertThat(config.poolSize()).isEqualTo(KekropDatabaseConfig.DEFAULT_POOL_SIZE);
        assertThat(config.schemaDropOrphans())
                .isEqualTo(KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS);
        assertThat(config.schemaChanges()).isEqualTo(KekropDatabaseConfig.DEFAULT_SCHEMA_CHANGES);
    }

    @Test
    @DisplayName("fromProperties() accepts 'schema-drop-orphans' case-insensitively")
    void fromPropertiesAcceptsSchemaDropOrphansCaseInsensitively() {
        Properties properties = new Properties();
        properties.setProperty("url", "jdbc:x");
        properties.setProperty("schema-drop-orphans", "FALSE");

        KekropDatabaseConfig config = KekropDatabaseConfigLoader.fromProperties(properties);

        assertThat(config.schemaDropOrphans()).isFalse();
    }

    @Test
    @DisplayName("fromProperties() fails fast when schema-drop-orphans is neither true nor false")
    void fromPropertiesFailsFastWhenSchemaDropOrphansIsNotABoolean() {
        Properties properties = new Properties();
        properties.setProperty("url", "jdbc:x");
        properties.setProperty("schema-drop-orphans", "yes");

        assertThatThrownBy(() -> KekropDatabaseConfigLoader.fromProperties(properties))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("schema-drop-orphans")
                .hasMessageContaining("yes");
    }

    @Test
    @DisplayName("fromProperties() defaults schema-changes to STRICT when absent")
    void fromPropertiesDefaultsSchemaChangesToStrictWhenAbsent() {
        Properties properties = new Properties();
        properties.setProperty("url", "jdbc:x");

        KekropDatabaseConfig config = KekropDatabaseConfigLoader.fromProperties(properties);

        assertThat(config.schemaChanges()).isEqualTo(SchemaChangesMode.STRICT);
    }

    @Test
    @DisplayName("fromProperties() accepts 'schema-changes' case-insensitively, both values")
    void fromPropertiesAcceptsSchemaChangesCaseInsensitively() {
        Properties strictProperties = new Properties();
        strictProperties.setProperty("url", "jdbc:x");
        strictProperties.setProperty("schema-changes", "STRICT");

        Properties autoProperties = new Properties();
        autoProperties.setProperty("url", "jdbc:x");
        autoProperties.setProperty("schema-changes", "Auto");

        assertThat(KekropDatabaseConfigLoader.fromProperties(strictProperties).schemaChanges())
                .isEqualTo(SchemaChangesMode.STRICT);
        assertThat(KekropDatabaseConfigLoader.fromProperties(autoProperties).schemaChanges())
                .isEqualTo(SchemaChangesMode.AUTO);
    }

    @Test
    @DisplayName("fromProperties() fails fast when schema-changes is neither strict nor auto")
    void fromPropertiesFailsFastWhenSchemaChangesIsNotRecognized() {
        Properties properties = new Properties();
        properties.setProperty("url", "jdbc:x");
        properties.setProperty("schema-changes", "sometimes");

        assertThatThrownBy(() -> KekropDatabaseConfigLoader.fromProperties(properties))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("schema-changes")
                .hasMessageContaining("sometimes");
    }

    @Test
    @DisplayName("fromProperties() fails fast when url is missing")
    void fromPropertiesFailsFastWhenUrlIsMissing() {
        Properties properties = new Properties();

        assertThatThrownBy(() -> KekropDatabaseConfigLoader.fromProperties(properties))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("url");
    }

    @Test
    @DisplayName("fromProperties() fails fast when pool-size is not a valid integer")
    void fromPropertiesFailsFastWhenPoolSizeIsNotAnInteger() {
        Properties properties = new Properties();
        properties.setProperty("url", "jdbc:x");
        properties.setProperty("pool-size", "not-a-number");

        assertThatThrownBy(() -> KekropDatabaseConfigLoader.fromProperties(properties))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("pool-size")
                .hasMessageContaining("not-a-number");
    }

    @Test
    @DisplayName("load() reads a real .properties file from disk")
    void loadReadsARealPropertiesFileFromDisk(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("database.properties");
        Files.writeString(file, "url=jdbc:postgresql://localhost/app\nuser=alice\npool-size=3\n");

        KekropDatabaseConfig config = KekropDatabaseConfigLoader.load(file);

        assertThat(config.url()).isEqualTo("jdbc:postgresql://localhost/app");
        assertThat(config.user()).isEqualTo("alice");
        assertThat(config.poolSize()).isEqualTo(3);
    }

    @Test
    @DisplayName("load() fails fast, wrapping the cause, when the file does not exist")
    void loadFailsFastWhenFileDoesNotExist(@TempDir Path tempDir) {
        Path missing = tempDir.resolve("does-not-exist.properties");

        assertThatThrownBy(() -> KekropDatabaseConfigLoader.load(missing))
                .isInstanceOf(KekropDatabaseException.class)
                .hasCauseInstanceOf(IOException.class);
    }

    // --- tryLoad / tryFromConfigSource ---

    /**
     * A class loader serving a synthetic {@value KekropConfigSource#RESOURCE_NAME} resource with the
     * given content, delegating every other lookup to this test class's own loader — the same technique
     * {@code KekropConfigSourceTest}'s {@code FixedResourcesClassLoader} uses, needed here because
     * {@code KekropConfigSource#forTesting} is package-private to {@code kekrop-lifecycle} and therefore
     * unreachable from this module's own test code.
     * <p>
     * <b>Overrides both {@code getResourceAsStream} and {@code getResources}
     * consistently.</b> {@code KekropConfigSource#load} now reads the classpath exclusively through
     * {@code ClassLoader#getResources} (to enforce its own one-file rule); a double overriding only
     * {@code getResourceAsStream} would silently look empty to it. {@code getResourceAsStream} is kept
     * serving the identical content regardless, so this double never disagrees with itself about what it
     * serves, whichever of the two methods a caller happens to use.
     */
    private static @NotNull ClassLoader classLoaderServing(@NotNull String propertiesContent) {
        return new ClassLoader(KekropDatabaseConfigLoaderTest.class.getClassLoader()) {
            @Override
            public InputStream getResourceAsStream(String name) {
                if (KekropConfigSource.RESOURCE_NAME.equals(name)) {
                    return new ByteArrayInputStream(
                            propertiesContent.getBytes(StandardCharsets.UTF_8));
                }
                return super.getResourceAsStream(name);
            }

            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                if (KekropConfigSource.RESOURCE_NAME.equals(name)) {
                    return Collections.enumeration(List.of(fakeResourceUrl(propertiesContent)));
                }
                return super.getResources(name);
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
    private static URL fakeResourceUrl(@NotNull String content) throws MalformedURLException {
        return URL.of(
                URI.create("test:/kekrop-database-core/" + KekropConfigSource.RESOURCE_NAME),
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

    @Test
    @DisplayName(
            "tryLoad() builds a config, applying the documented defaults, when the shared config "
                    + "source supplies a url")
    void tryLoadBuildsConfigWhenUrlIsPresent() {
        ClassLoader classLoader =
                classLoaderServing(
                        "database.url=jdbc:postgresql://localhost/app\ndatabase.user=alice\ndatabase.pool-size=5\n");

        Optional<KekropDatabaseConfig> config =
                KekropDatabaseConfigLoader.tryLoad(classLoader, Map.of());

        assertThat(config).isPresent();
        assertThat(config.get().url()).isEqualTo("jdbc:postgresql://localhost/app");
        assertThat(config.get().user()).isEqualTo("alice");
        assertThat(config.get().poolSize()).isEqualTo(5);
        assertThat(config.get().name()).isEqualTo(KekropDatabaseConfig.DEFAULT_NAME);
        assertThat(config.get().tableNamePrefix())
                .isEqualTo(KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX);
    }

    @Test
    @DisplayName(
            "tryLoad() returns empty when the source has no url at all — the one key with no "
                    + "sensible default")
    void tryLoadReturnsEmptyWhenUrlIsAbsent() {
        ClassLoader classLoader = classLoaderServing("database.name=only-a-name\n");

        assertThat(KekropDatabaseConfigLoader.tryLoad(classLoader, Map.of())).isEmpty();
    }

    @Test
    @DisplayName("tryLoad() returns empty when the classpath carries no kekrop.properties at all")
    void tryLoadReturnsEmptyWhenNoFileIsOnTheClasspath() throws IOException {
        // An empty class loader (no parent, no classpath entries): getResourceAsStream resolves to
        // null,
        // so the source has nothing to read — matches KekropConfigSourceTest's own precedent. The
        // empty
        // environment map is what actually makes this deterministic: without it, a
        // real DATABASE_URL on the machine running the build would still resolve, since the
        // environment
        // is checked regardless of whether the file exists.
        try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
            assertThat(KekropDatabaseConfigLoader.tryLoad(empty, Map.of())).isEmpty();
        }
    }

    @Test
    @DisplayName("tryLoad() still fails fast when a present pool-size is not a valid integer")
    void tryLoadFailsFastWhenPoolSizeIsNotAnInteger() {
        ClassLoader classLoader =
                classLoaderServing("database.url=jdbc:x\ndatabase.pool-size=not-a-number\n");

        assertThatThrownBy(() -> KekropDatabaseConfigLoader.tryLoad(classLoader, Map.of()))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("pool-size")
                .hasMessageContaining("not-a-number");
    }

    @Test
    @DisplayName(
            "tryLoad() lets an explicit environment override the file, exactly as KekropConfigSource "
                    + "documents — the half of the precedence contract nothing here proved before")
    void tryLoadPrefersEnvironmentOverFile() {
        ClassLoader classLoader =
                classLoaderServing(
                        "database.url=jdbc:file-value\ndatabase.user=file-user\ndatabase.pool-size=3\n");
        Map<String, String> environment = Map.of("DATABASE_URL", "jdbc:environment-value");

        Optional<KekropDatabaseConfig> config =
                KekropDatabaseConfigLoader.tryLoad(classLoader, environment);

        assertThat(config).isPresent();
        assertThat(config.get().url())
                .as("the environment entry must win over the file's own url")
                .isEqualTo("jdbc:environment-value");
        // A key with no matching environment entry still comes from the file — the environment
        // overrides
        // per-key, it does not blank out the rest of the file.
        assertThat(config.get().user()).isEqualTo("file-user");
        assertThat(config.get().poolSize()).isEqualTo(3);
    }

    @Test
    @DisplayName(
            "tryLoad() lets DATABASE_SCHEMA_CHANGES override the file, via KekropConfigSource's own "
                    + "name mapping ('database.schema-changes' -> 'DATABASE_SCHEMA_CHANGES')")
    void tryLoadLetsDatabaseSchemaChangesEnvironmentVariableOverrideTheFile() {
        ClassLoader classLoader =
                classLoaderServing("database.url=jdbc:x\ndatabase.schema-changes=strict\n");
        Map<String, String> environment = Map.of("DATABASE_SCHEMA_CHANGES", "auto");

        Optional<KekropDatabaseConfig> config =
                KekropDatabaseConfigLoader.tryLoad(classLoader, environment);

        assertThat(config).isPresent();
        assertThat(config.get().schemaChanges()).isEqualTo(SchemaChangesMode.AUTO);
    }

    @Test
    @DisplayName("fromProperties() trims the numeric and enumerated values before parsing them")
    void fromPropertiesTrimsNumericAndEnumeratedValues() {
        Properties properties = new Properties();
        properties.setProperty("url", "jdbc:postgresql://localhost/app");
        properties.setProperty("pool-size", "  5 ");
        properties.setProperty("schema-drop-orphans", " FALSE ");
        properties.setProperty("schema-changes", "  Auto ");

        KekropDatabaseConfig config = KekropDatabaseConfigLoader.fromProperties(properties);

        assertThat(config.poolSize()).isEqualTo(5);
        assertThat(config.schemaDropOrphans()).isFalse();
        assertThat(config.schemaChanges()).isEqualTo(SchemaChangesMode.AUTO);
    }

    @Test
    @DisplayName("fromProperties() names both allowed values when schema-changes is not recognized")
    void fromPropertiesNamesTheAllowedSchemaChangesValues() {
        Properties properties = new Properties();
        properties.setProperty("url", "jdbc:x");
        properties.setProperty("schema-changes", "sometimes");

        assertThatThrownBy(() -> KekropDatabaseConfigLoader.fromProperties(properties))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("'strict' or 'auto'");
    }
}
