package org.kekrop.database.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;

// Pins DATABASE-CORE-CONFIG-3, DATABASE-CORE-CONFIG-4, DATABASE-CORE-CONFIG-5.
/**
 * Bucket-A contract oracle for {@link KekropDatabaseConfig}, pinning the contract:
 * the exact component set, non-blank/positive validation, and the {@code DEFAULT_*} constants.
 */
@DisplayName("KekropDatabaseConfig contract")
class KekropDatabaseConfigTest {

    @Test
    @DisplayName(
            "declares exactly the components "
                    + "url/user/password/dialect/name/tableNamePrefix/poolSize/schemaDropOrphans/schemaChanges")
    void declaresExactlyTheContractComponents() {
        assertThat(KekropDatabaseConfig.class.getRecordComponents())
                .extracting(RecordComponent::getName)
                .containsExactly(
                        "url",
                        "user",
                        "password",
                        "dialect",
                        "name",
                        "tableNamePrefix",
                        "poolSize",
                        "schemaDropOrphans",
                        "schemaChanges");
    }

    @Test
    @DisplayName("a fully-populated instance exposes every component as given")
    void fullyPopulatedInstanceExposesEveryComponent() {
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://localhost/app",
                        "alice",
                        "secret",
                        "postgres",
                        "primary",
                        "app_",
                        5,
                        false,
                        SchemaChangesMode.AUTO);

        assertThat(config.url()).isEqualTo("jdbc:postgresql://localhost/app");
        assertThat(config.user()).isEqualTo("alice");
        assertThat(config.password()).isEqualTo("secret");
        assertThat(config.dialect()).isEqualTo("postgres");
        assertThat(config.name()).isEqualTo("primary");
        assertThat(config.tableNamePrefix()).isEqualTo("app_");
        assertThat(config.poolSize()).isEqualTo(5);
        assertThat(config.schemaDropOrphans()).isFalse();
        assertThat(config.schemaChanges()).isEqualTo(SchemaChangesMode.AUTO);
    }

    @Test
    @DisplayName(
            "the earlier 8-arg compatibility constructor defaults schemaChanges to AUTO — "
                    + "preserving every pre-existing caller's observed behaviour, never the new STRICT production "
                    + "default (see the constructor's own Javadoc)")
    @SuppressWarnings(
            "deprecation") // deliberately pins the deprecated constructor's own AUTO default
    void compatibilityConstructorDefaultsSchemaChangesToAuto() {
        KekropDatabaseConfig config =
                new KekropDatabaseConfig("jdbc:x", null, null, null, "default", "", 10, true);

        assertThat(config.schemaChanges()).isEqualTo(SchemaChangesMode.AUTO);
    }

    @Test
    @DisplayName("user/password/dialect may all be null")
    void userPasswordDialectMayBeNull() {
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:postgresql://localhost/app",
                        null,
                        null,
                        null,
                        "default",
                        "",
                        10,
                        true,
                        SchemaChangesMode.AUTO);

        assertThat(config.user()).isNull();
        assertThat(config.password()).isNull();
        assertThat(config.dialect()).isNull();
    }

    @Test
    @DisplayName("rejects a null url")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullUrl() {
        assertThatThrownBy(() ->
                        new KekropDatabaseConfig(
                                null,
                                null,
                                null,
                                null,
                                "default",
                                "",
                                10,
                                true,
                                SchemaChangesMode.AUTO))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a blank url")
    void rejectsBlankUrl() {
        assertThatThrownBy(() ->
                        new KekropDatabaseConfig(
                                "  ",
                                null,
                                null,
                                null,
                                "default",
                                "",
                                10,
                                true,
                                SchemaChangesMode.AUTO))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("url");
    }

    @Test
    @DisplayName("rejects a null name")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullName() {
        assertThatThrownBy(() ->
                        new KekropDatabaseConfig(
                                "jdbc:x",
                                null,
                                null,
                                null,
                                null,
                                "",
                                10,
                                true,
                                SchemaChangesMode.AUTO))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a blank name")
    void rejectsBlankName() {
        assertThatThrownBy(() ->
                        new KekropDatabaseConfig(
                                "jdbc:x",
                                null,
                                null,
                                null,
                                " ",
                                "",
                                10,
                                true,
                                SchemaChangesMode.AUTO))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("rejects a null tableNamePrefix")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullTableNamePrefix() {
        assertThatThrownBy(() ->
                        new KekropDatabaseConfig(
                                "jdbc:x",
                                null,
                                null,
                                null,
                                "default",
                                null,
                                10,
                                true,
                                SchemaChangesMode.AUTO))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("rejects a poolSize below 1")
    void rejectsPoolSizeBelowOne() {
        assertThatThrownBy(() ->
                        new KekropDatabaseConfig(
                                "jdbc:x",
                                null,
                                null,
                                null,
                                "default",
                                "",
                                0,
                                true,
                                SchemaChangesMode.AUTO))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("poolSize");
    }

    @Test
    @DisplayName("rejects a null schemaChanges")
    @SuppressWarnings("DataFlowIssue") // intentional null to a @NotNull param, asserting fail-fast
    // (INFRA-SUPPRESS-9)
    void rejectsNullSchemaChanges() {
        assertThatThrownBy(() ->
                        new KekropDatabaseConfig(
                                "jdbc:x", null, null, null, "default", "", 10, true, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "DEFAULT_NAME/DEFAULT_TABLE_NAME_PREFIX/DEFAULT_POOL_SIZE/DEFAULT_SCHEMA_DROP_ORPHANS/"
                    + "DEFAULT_SCHEMA_CHANGES are usable directly to build a default-shaped config")
    void defaultConstantsAreUsableDirectly() {
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:x",
                        null,
                        null,
                        null,
                        KekropDatabaseConfig.DEFAULT_NAME,
                        KekropDatabaseConfig.DEFAULT_TABLE_NAME_PREFIX,
                        KekropDatabaseConfig.DEFAULT_POOL_SIZE,
                        KekropDatabaseConfig.DEFAULT_SCHEMA_DROP_ORPHANS,
                        KekropDatabaseConfig.DEFAULT_SCHEMA_CHANGES);

        assertThat(config.name()).isEqualTo("default");
        assertThat(config.tableNamePrefix()).isEqualTo("kekrop_");
        assertThat(config.poolSize()).isEqualTo(10);
        assertThat(config.schemaDropOrphans()).isTrue();
        assertThat(config.schemaChanges()).isEqualTo(SchemaChangesMode.STRICT);
    }

    @Test
    @DisplayName("DEFAULT_SCHEMA_CHANGES is STRICT — the production default")
    void defaultSchemaChangesIsStrict() {
        assertThat(KekropDatabaseConfig.DEFAULT_SCHEMA_CHANGES).isEqualTo(SchemaChangesMode.STRICT);
    }

    @Test
    @DisplayName("two instances with equal components are equal and share a hash code")
    void valueEquality() {
        KekropDatabaseConfig first =
                new KekropDatabaseConfig(
                        "jdbc:x",
                        "u",
                        "p",
                        "postgres",
                        "default",
                        "",
                        10,
                        true,
                        SchemaChangesMode.AUTO);
        KekropDatabaseConfig second =
                new KekropDatabaseConfig(
                        "jdbc:x",
                        "u",
                        "p",
                        "postgres",
                        "default",
                        "",
                        10,
                        true,
                        SchemaChangesMode.AUTO);

        assertThat(first).isEqualTo(second);
        assertThat(first.hashCode()).isEqualTo(second.hashCode());
    }

    @Test
    @DisplayName("toString() masks a non-null password instead of printing it in plain text")
    void toStringMasksPassword() {
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:x",
                        "alice",
                        "s3cr3t",
                        null,
                        "default",
                        "",
                        10,
                        true,
                        SchemaChangesMode.AUTO);

        assertThat(config.toString()).doesNotContain("s3cr3t").contains("password=***");
    }

    @Test
    @DisplayName("toString() reports a null password as-is (nothing to leak)")
    void toStringReportsNullPasswordAsIs() {
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:x",
                        null,
                        null,
                        null,
                        "default",
                        "",
                        10,
                        true,
                        SchemaChangesMode.AUTO);

        assertThat(config.toString()).contains("password=null");
    }

    @Test
    @DisplayName("toString() reports schemaDropOrphans as-is (not a secret)")
    void toStringReportsSchemaDropOrphans() {
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:x",
                        null,
                        null,
                        null,
                        "default",
                        "",
                        10,
                        false,
                        SchemaChangesMode.AUTO);

        assertThat(config.toString()).contains("schemaDropOrphans=false");
    }

    @Test
    @DisplayName(
            "the earlier 8-arg constructor is @Deprecated; the canonical 9-arg one is not "
                    + "(-Xlint:all -Werror must catch every reactor-internal call site "
                    + "that still uses the silently-AUTO shape)")
    void eightArgConstructorIsDeprecatedNineArgOneIsNot() throws NoSuchMethodException {
        Constructor<KekropDatabaseConfig> eightArg =
                KekropDatabaseConfig.class.getConstructor(
                        String.class,
                        String.class,
                        String.class,
                        String.class,
                        String.class,
                        String.class,
                        int.class,
                        boolean.class);
        Constructor<KekropDatabaseConfig> nineArg =
                KekropDatabaseConfig.class.getConstructor(
                        String.class,
                        String.class,
                        String.class,
                        String.class,
                        String.class,
                        String.class,
                        int.class,
                        boolean.class,
                        SchemaChangesMode.class);

        assertThat(eightArg.isAnnotationPresent(Deprecated.class))
                .as("the earlier 8-arg constructor must be @Deprecated")
                .isTrue();
        assertThat(nineArg.isAnnotationPresent(Deprecated.class))
                .as("the canonical 9-arg constructor must NOT be @Deprecated")
                .isFalse();
    }

    @Test
    @DisplayName("toString() reports schemaChanges as-is (not a secret)")
    void toStringReportsSchemaChanges() {
        KekropDatabaseConfig config =
                new KekropDatabaseConfig(
                        "jdbc:x",
                        null,
                        null,
                        null,
                        "default",
                        "",
                        10,
                        true,
                        SchemaChangesMode.AUTO);

        assertThat(config.toString()).contains("schemaChanges=AUTO");
    }
}
