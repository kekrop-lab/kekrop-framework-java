package org.kekrop.database.core.config;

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

// Pins DATABASE-CORE-CONFIG-13.
/**
 * Drift guard for {@code kekrop-database-core}'s own shipped
 * {@value KekropConfigDescriptorReader#RESOURCE_NAME}: asserts the
 * descriptor declares exactly the key set {@link KekropDatabaseConfigLoader} actually reads, that every
 * declared default backed by a {@link KekropDatabaseConfig} {@code DEFAULT_*} constant equals it, that
 * every key with no such constant (no sensible compiled-in default) declares a blank default instead,
 * and that only {@code database.password} and {@code database.url} are flagged a secret (a JDBC URL may
 * embed credentials) — so the descriptor can never silently drift from the code it describes.
 * <p>
 * Reads the resource through the real classpath (this test class's own class loader), never a fake
 * fixture — the point of this oracle is that the file actually shipped under
 * {@code src/main/resources} round-trips through {@link KekropConfigDescriptorReader} correctly.
 */
class KekropDatabaseConfigDescriptorTest {

    @NotNull
    private static List<KekropConfigKeyDescriptor> databaseDescriptors() {
        return KekropConfigDescriptorReader.load(
                        KekropDatabaseConfigDescriptorTest.class.getClassLoader())
                .stream()
                .filter(descriptor ->
                        descriptor.key().startsWith(KekropDatabaseConfigLoader.PREFIX + "."))
                .toList();
    }

    @NotNull
    private static Map<String, KekropConfigKeyDescriptor> databaseDescriptorsByKey() {
        return databaseDescriptors().stream()
                .collect(
                        Collectors.toMap(KekropConfigKeyDescriptor::key, descriptor -> descriptor));
    }

    @NotNull
    private static String key(@NotNull String suffix) {
        return KekropDatabaseConfigLoader.PREFIX + "." + suffix;
    }

    @Test
    void declaresExactlyTheKeysTheLoaderReads() {
        Set<String> descriptorKeys =
                databaseDescriptors().stream()
                        .map(KekropConfigKeyDescriptor::key)
                        .collect(Collectors.toSet());

        assertThat(descriptorKeys)
                .containsExactlyInAnyOrder(
                        key(KekropDatabaseConfigLoader.KEY_URL),
                        key(KekropDatabaseConfigLoader.KEY_USER),
                        key(KekropDatabaseConfigLoader.KEY_PASSWORD),
                        key(KekropDatabaseConfigLoader.KEY_DIALECT),
                        key(KekropDatabaseConfigLoader.KEY_NAME),
                        key(KekropDatabaseConfigLoader.KEY_TABLE_NAME_PREFIX),
                        key(KekropDatabaseConfigLoader.KEY_POOL_SIZE),
                        key(KekropDatabaseConfigLoader.KEY_SCHEMA_DROP_ORPHANS),
                        key(KekropDatabaseConfigLoader.KEY_SCHEMA_CHANGES));
    }

    @Test
    void defaultsMatchKekropDatabaseConfigsOwnDefaults() {
        Map<String, KekropConfigKeyDescriptor> byKey = databaseDescriptorsByKey();

        assertThat(byKey.get(key(KekropDatabaseConfigLoader.KEY_NAME)).defaultValue())
                .isEqualTo(KekropDatabaseConfig.DEFAULT_NAME);
        assertThat(byKey.get(key(KekropDatabaseConfigLoader.KEY_TABLE_NAME_PREFIX)).defaultValue())
                .isEqualTo(KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX);
        assertThat(byKey.get(key(KekropDatabaseConfigLoader.KEY_POOL_SIZE)).defaultValue())
                .isEqualTo(String.valueOf(KekropDatabaseConfig.DEFAULT_POOL_SIZE));
        assertThat(
                        byKey.get(key(KekropDatabaseConfigLoader.KEY_SCHEMA_DROP_ORPHANS))
                                .defaultValue())
                .isEqualTo(String.valueOf(KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS));
        // The descriptor's own default text is lower-case ("strict"/"auto", matching what a user
        // actually types into kekrop.properties/the env var -
        // KekropDatabaseConfigLoader#parseSchemaChanges
        // accepts it case-insensitively), unlike SchemaChangesMode#toString()'s upper-case enum
        // name.
        assertThat(byKey.get(key(KekropDatabaseConfigLoader.KEY_SCHEMA_CHANGES)).defaultValue())
                .isEqualTo(
                        KekropDatabaseConfig.DEFAULT_SCHEMA_CHANGES
                                .name()
                                .toLowerCase(Locale.ROOT));
    }

    @Test
    void keysWithNoCompiledInDefaultDeclareABlankDefault() {
        Map<String, KekropConfigKeyDescriptor> byKey = databaseDescriptorsByKey();

        assertThat(byKey.get(key(KekropDatabaseConfigLoader.KEY_URL)).defaultValue()).isBlank();
        assertThat(byKey.get(key(KekropDatabaseConfigLoader.KEY_USER)).defaultValue()).isBlank();
        assertThat(byKey.get(key(KekropDatabaseConfigLoader.KEY_PASSWORD)).defaultValue())
                .isBlank();
        assertThat(byKey.get(key(KekropDatabaseConfigLoader.KEY_DIALECT)).defaultValue()).isBlank();
    }

    @Test
    void onlyPasswordAndUrlAreFlaggedSecret() {
        Map<String, KekropConfigKeyDescriptor> byKey = databaseDescriptorsByKey();
        Set<String> secretKeys =
                Set.of(
                        key(KekropDatabaseConfigLoader.KEY_PASSWORD),
                        key(KekropDatabaseConfigLoader.KEY_URL));

        assertThat(byKey.get(key(KekropDatabaseConfigLoader.KEY_PASSWORD)).secret()).isTrue();
        // database.url is flagged secret too - a JDBC URL may embed credentials
        // (jdbc:postgresql://user:password@host/db), so it must be masked wherever
        // KekropConfigStartupLog logs effective settings, exactly like database.password.
        assertThat(byKey.get(key(KekropDatabaseConfigLoader.KEY_URL)).secret()).isTrue();
        assertThat(databaseDescriptors())
                .filteredOn(descriptor -> !secretKeys.contains(descriptor.key()))
                .allSatisfy(descriptor -> assertThat(descriptor.secret()).isFalse());
    }

    @Test
    void everyDescribedKeyCarriesANonBlankTypeAndDescription() {
        assertThat(databaseDescriptors())
                .allSatisfy(descriptor -> {
                    assertThat(descriptor.type()).isNotBlank();
                    assertThat(descriptor.description()).isNotBlank();
                });
    }
}
