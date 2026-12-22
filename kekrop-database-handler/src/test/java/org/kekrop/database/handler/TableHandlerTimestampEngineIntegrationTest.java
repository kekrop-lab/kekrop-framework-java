package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.handler.fixture.AttributeDonorBase;
import org.kekrop.database.handler.fixture.AttributeDonorParent;
import org.kekrop.database.handler.fixture.DonorCreatedAtNameCollisionEntity;
import org.kekrop.database.handler.fixture.DonorCreatedAtNameFlagOffEntity;
import org.kekrop.database.handler.fixture.DonorExplicitCreatedAtNameCollisionEntity;
import org.kekrop.database.handler.fixture.DonorExplicitCreatedAtNameDonor;
import org.kekrop.database.handler.fixture.DonorUpdatedAtNameCollisionEntity;
import org.kekrop.database.handler.fixture.HandWrittenTimestampAccessorsEntity;
import org.kekrop.database.handler.fixture.MixedTimestampAccessorsEntity;
import org.kekrop.database.handler.fixture.NoAttributesEntity;
import org.kekrop.database.handler.fixture.ThreeLevelDonorCreatedAtNameCollisionEntity;
import org.kekrop.database.handler.fixture.TimestampBothFlagsEntity;
import org.kekrop.database.handler.fixture.TimestampCreatedOnlyEntity;
import org.kekrop.database.handler.fixture.TimestampUpdatedOnlyEntity;
import org.kekrop.engine.KekropEngine;

/**
 * The end-to-end oracle for the implicit {@code created_at}/{@code updated_at} columns,
 * driven through a real {@link KekropEngine} run over compiled {@code .class} fixtures —
 * same reflection-over-a-fresh-classloader style as {@code TableHandlerVersionEngineIntegrationTest},
 * whose Javadoc explains the rationale in full.
 * <p>
 * Covers the generated member set for all four flag combinations
 * (off/off, on/off, off/on, on/on), the flag-off {@code createdAt}/{@code updatedAt} accessor
 * throwing with the flag named, hydration off a real {@code ResultSet}-shaped fixture, the {@code
 * EntityAccess} shell's conditional {@code writeCreatedAt}/{@code writeUpdatedAt} overrides, and the
 * baked {@code TableMeta} contribution. The reserved-name violation itself (conditional on the matching
 * flag) is pinned at the hand-built-model level in {@code TableHandlerTest} — precedent: every other
 * validation in this module.
 */
@DisplayName("TableHandler implicit created_at/updated_at columns")
class TableHandlerTimestampEngineIntegrationTest {

    // --- Generated member set, per flag combination
    // -------------------------------------------------------

    // Pins DATABASE-HANDLER-TIMESTAMP-1.
    @Test
    @DisplayName(
            "off/off: an entity with neither flag set gets NEITHER hidden field NOR writer — "
                    + "byte-for-byte what it generated before this feature")
    void bothFlagsOffGeneratesNeitherHiddenFieldNorWriter(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, NoAttributesEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(NoAttributesEntity.class.getName(), true, loader);

            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropCreatedAt"))
                    .isInstanceOf(NoSuchFieldException.class);
            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropUpdatedAt"))
                    .isInstanceOf(NoSuchFieldException.class);
            assertThatThrownBy(() ->
                            entityClass.getDeclaredMethod("kekropWriteCreatedAt", Instant.class))
                    .isInstanceOf(NoSuchMethodException.class);
            assertThatThrownBy(() ->
                            entityClass.getDeclaredMethod("kekropWriteUpdatedAt", Instant.class))
                    .isInstanceOf(NoSuchMethodException.class);
        }
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-1.
    @Test
    @DisplayName(
            "on/off: @Table(createdAt = true) alone generates ONLY the created_at hidden field/writer")
    void createdAtOnlyFlagGeneratesOnlyTheCreatedAtMemberSet(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TimestampCreatedOnlyEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampCreatedOnlyEntity.class.getName(), true, loader);
            Class<?> instantClass = Class.forName(Instant.class.getName(), false, loader);

            Field createdAtField = entityClass.getDeclaredField("kekropCreatedAt");
            assertThat(Modifier.isPrivate(createdAtField.getModifiers())).isTrue();
            assertThat(createdAtField.getType()).isEqualTo(instantClass);

            Method writeCreatedAt =
                    entityClass.getDeclaredMethod("kekropWriteCreatedAt", instantClass);
            assertThat(Modifier.isPrivate(writeCreatedAt.getModifiers())).isFalse();
            assertThat(Modifier.isPublic(writeCreatedAt.getModifiers())).isFalse();
            assertThat(writeCreatedAt.getReturnType()).isEqualTo(void.class);

            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropUpdatedAt"))
                    .isInstanceOf(NoSuchFieldException.class);
            assertThatThrownBy(() ->
                            entityClass.getDeclaredMethod("kekropWriteUpdatedAt", instantClass))
                    .isInstanceOf(NoSuchMethodException.class);
        }
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-1.
    @Test
    @DisplayName(
            "off/on: @Table(updatedAt = true) alone generates ONLY the updated_at hidden field/writer")
    void updatedAtOnlyFlagGeneratesOnlyTheUpdatedAtMemberSet(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TimestampUpdatedOnlyEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampUpdatedOnlyEntity.class.getName(), true, loader);
            Class<?> instantClass = Class.forName(Instant.class.getName(), false, loader);

            Field updatedAtField = entityClass.getDeclaredField("kekropUpdatedAt");
            assertThat(Modifier.isPrivate(updatedAtField.getModifiers())).isTrue();
            assertThat(updatedAtField.getType()).isEqualTo(instantClass);

            Method writeUpdatedAt =
                    entityClass.getDeclaredMethod("kekropWriteUpdatedAt", instantClass);
            assertThat(Modifier.isPrivate(writeUpdatedAt.getModifiers())).isFalse();
            assertThat(Modifier.isPublic(writeUpdatedAt.getModifiers())).isFalse();
            assertThat(writeUpdatedAt.getReturnType()).isEqualTo(void.class);

            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropCreatedAt"))
                    .isInstanceOf(NoSuchFieldException.class);
            assertThatThrownBy(() ->
                            entityClass.getDeclaredMethod("kekropWriteCreatedAt", instantClass))
                    .isInstanceOf(NoSuchMethodException.class);
        }
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-1.
    @Test
    @DisplayName("on/on: both flags set generates BOTH hidden fields/writers")
    void bothFlagsOnGeneratesBothMemberSets(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TimestampBothFlagsEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampBothFlagsEntity.class.getName(), true, loader);
            Class<?> instantClass = Class.forName(Instant.class.getName(), false, loader);

            assertThat(entityClass.getDeclaredField("kekropCreatedAt")).isNotNull();
            assertThat(entityClass.getDeclaredField("kekropUpdatedAt")).isNotNull();
            assertThat(entityClass.getDeclaredMethod("kekropWriteCreatedAt", instantClass))
                    .isNotNull();
            assertThat(entityClass.getDeclaredMethod("kekropWriteUpdatedAt", instantClass))
                    .isNotNull();
        }
    }

    // --- createdAt()/updatedAt() public overrides
    // ----------------------------------------------------------

    // Pins DATABASE-HANDLER-TIMESTAMP-2, DATABASE-HANDLER-CONTRACT-1.
    @Test
    @DisplayName(
            "createdAt()/updatedAt() are generated for EVERY @Table entity, even with both flags off, "
                    + "and throw an addressed KekropDatabaseException naming the class and the flag to switch on")
    void bothAccessorsThrowWhenBothFlagsAreOff(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, NoAttributesEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(NoAttributesEntity.class.getName(), true, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Class<?> kekropDatabaseExceptionClass =
                    Class.forName(KekropDatabaseException.class.getName(), false, loader);

            assertThatThrownBy(() -> invokeInstance(entityClass.getMethod("createdAt"), entity))
                    .isInstanceOf(kekropDatabaseExceptionClass)
                    .hasMessageContaining(NoAttributesEntity.class.getName())
                    .hasMessageContaining("createdAt = true");
            assertThatThrownBy(() -> invokeInstance(entityClass.getMethod("updatedAt"), entity))
                    .isInstanceOf(kekropDatabaseExceptionClass)
                    .hasMessageContaining(NoAttributesEntity.class.getName())
                    .hasMessageContaining("updatedAt = true");
        }
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-2.
    @Test
    @DisplayName(
            "createdAt()/updatedAt() return the hidden field's value when the matching flag is on")
    void accessorsReturnTheHiddenFieldWhenFlagIsOn(@TempDir Path classesDir) throws Throwable {
        copyCompiledClassInto(classesDir, TimestampBothFlagsEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampBothFlagsEntity.class.getName(), true, loader);
            Class<?> instantClass = Class.forName(Instant.class.getName(), false, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();

            Method writeCreatedAt =
                    entityClass.getDeclaredMethod("kekropWriteCreatedAt", instantClass);
            writeCreatedAt.setAccessible(true);
            invokeInstance(writeCreatedAt, entity, Instant.EPOCH);
            Method writeUpdatedAt =
                    entityClass.getDeclaredMethod("kekropWriteUpdatedAt", instantClass);
            writeUpdatedAt.setAccessible(true);
            invokeInstance(writeUpdatedAt, entity, Instant.EPOCH.plusSeconds(60));

            assertThat(invokeInstance(entityClass.getMethod("createdAt"), entity))
                    .isEqualTo(Instant.EPOCH);
            assertThat(invokeInstance(entityClass.getMethod("updatedAt"), entity))
                    .isEqualTo(Instant.EPOCH.plusSeconds(60));
        }
    }

    // --- per-method skip: hand-written createdAt/updatedAt are preserved verbatim
    // -------------------

    // Pins DATABASE-HANDLER-TIMESTAMP-2.
    @Test
    @DisplayName(
            "both hand-written timestamp accessors (createdAt()/updatedAt()) on an entity that "
                    + "declares a body for each are preserved verbatim — the handler never generates an override "
                    + "for an accessor the user already wrote a body for (D3, mirroring the id()/save()/delete() "
                    + "skip; method-body opacity)")
    void handWrittenTimestampAccessorsArePreservedVerbatim(@TempDir Path classesDir)
            throws Throwable {
        copyCompiledClassInto(classesDir, HandWrittenTimestampAccessorsEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(
                            HandWrittenTimestampAccessorsEntity.class.getName(), true, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();

            // getDeclaredMethod: the hidden kekropCreatedAt/kekropUpdatedAt fields still exist
            // (both
            // flags are on), but the accessor itself must be the user's own, never
            // handler-generated.
            assertThat(invokeInstance(entityClass.getMethod("createdAt"), entity))
                    .as(
                            "createdAt() must return its own fixed sentinel, never the generated read of the "
                                    + "kekropCreatedAt field (which would be null — no write accessor is ever "
                                    + "invoked by this test)")
                    .isEqualTo(Instant.EPOCH.plusSeconds(1));
            assertThat(invokeInstance(entityClass.getMethod("updatedAt"), entity))
                    .as(
                            "updatedAt() must return its own fixed sentinel, never the generated read of the "
                                    + "kekropUpdatedAt field")
                    .isEqualTo(Instant.EPOCH.plusSeconds(2));
        }
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-2.
    @Test
    @DisplayName(
            "a mix of hand-written (createdAt()) and generated (updatedAt()) timestamp accessors on "
                    + "the SAME entity is legal, mirroring MixedContractMethodsEntity's own id()/save()/delete() "
                    + "mix: the hand-written createdAt() is preserved verbatim while updatedAt() is still "
                    + "handler-generated and reads the kekropUpdatedAt backing field")
    void mixedHandWrittenAndGeneratedTimestampAccessorsAreBothHonored(@TempDir Path classesDir)
            throws Throwable {
        copyCompiledClassInto(classesDir, MixedTimestampAccessorsEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(MixedTimestampAccessorsEntity.class.getName(), true, loader);
            Class<?> instantClass = Class.forName(Instant.class.getName(), false, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();

            assertThat(invokeInstance(entityClass.getMethod("createdAt"), entity))
                    .as(
                            "the hand-written createdAt() must return its own fixed sentinel, never the "
                                    + "generated read of the kekropCreatedAt field")
                    .isEqualTo(Instant.EPOCH.plusSeconds(3));

            // getDeclaredMethod: updatedAt() is left undeclared in this fixture's own source, so
            // this
            // only succeeds once the handler has actually generated the override on the entity.
            Method generatedUpdatedAt = entityClass.getDeclaredMethod("updatedAt");
            assertThat(invokeInstance(generatedUpdatedAt, entity))
                    .as(
                            "a fresh instance's GENERATED updatedAt() must read the kekropUpdatedAt field, "
                                    + "which is still null — proof it genuinely reads the backing field, not a "
                                    + "stub")
                    .isNull();

            Method writeUpdatedAt =
                    entityClass.getDeclaredMethod("kekropWriteUpdatedAt", instantClass);
            writeUpdatedAt.setAccessible(true);
            invokeInstance(writeUpdatedAt, entity, Instant.EPOCH.plusSeconds(4));

            assertThat(invokeInstance(generatedUpdatedAt, entity))
                    .as(
                            "updatedAt() must read back the SAME kekropUpdatedAt field kekropWriteUpdatedAt(...) "
                                    + "just wrote")
                    .isEqualTo(Instant.EPOCH.plusSeconds(4));
        }
    }

    // --- Hydration
    // ------------------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-TIMESTAMP-3.
    @Test
    @DisplayName(
            "kekropFromRow hydrates kekropCreatedAt/kekropUpdatedAt off the 'created_at'/'updated_at' "
                    + "columns via JdbcValues.instant, mirroring the framework-owned version arm")
    void kekropFromRowHydratesBothTimestampColumns(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TimestampBothFlagsEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampBothFlagsEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, TimestampBothFlagsEntity.class);

            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 9L);
            columns.put("version", 1L);
            columns.put("created_at", Instant.EPOCH);
            columns.put("updated_at", Instant.EPOCH.plusSeconds(120));
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Method fromRow = shellClass.getMethod("fromRow", ResultSet.class);
            Object entity = fromRow.invoke(shell, resultSet);

            assertThat(fieldValue(entityClass, entity, "kekropCreatedAt")).isEqualTo(Instant.EPOCH);
            assertThat(fieldValue(entityClass, entity, "kekropUpdatedAt"))
                    .isEqualTo(Instant.EPOCH.plusSeconds(120));
        }
    }

    // --- kekropAttributeValue answers for the reserved names
    // -------------------------------------------------

    // Pins DATABASE-HANDLER-TIMESTAMP-4.
    @Test
    @DisplayName(
            "kekropAttributeValue answers for 'created_at'/'updated_at' when the matching flag is on")
    void kekropAttributeValueAnswersForBothReservedNames(@TempDir Path classesDir)
            throws Throwable {
        copyCompiledClassInto(classesDir, TimestampBothFlagsEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampBothFlagsEntity.class.getName(), true, loader);
            Class<?> instantClass = Class.forName(Instant.class.getName(), false, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();

            Method writeCreatedAt =
                    entityClass.getDeclaredMethod("kekropWriteCreatedAt", instantClass);
            writeCreatedAt.setAccessible(true);
            invokeInstance(writeCreatedAt, entity, Instant.EPOCH);
            Method writeUpdatedAt =
                    entityClass.getDeclaredMethod("kekropWriteUpdatedAt", instantClass);
            writeUpdatedAt.setAccessible(true);
            invokeInstance(writeUpdatedAt, entity, Instant.EPOCH.plusSeconds(60));

            Method attributeValue =
                    entityClass.getDeclaredMethod("kekropAttributeValue", String.class);
            attributeValue.setAccessible(true);
            assertThat(invokeInstance(attributeValue, entity, "created_at"))
                    .isEqualTo(Instant.EPOCH);
            assertThat(invokeInstance(attributeValue, entity, "updated_at"))
                    .isEqualTo(Instant.EPOCH.plusSeconds(60));
        }
    }

    // --- EntityAccess shell delegation
    // ------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-SHELL-6.
    @Test
    @DisplayName(
            "the shell declares writeCreatedAt/writeUpdatedAt ONLY when the matching flag is on, and "
                    + "each delegates into the SAME entity's own kekropWriteCreatedAt/kekropWriteUpdatedAt")
    void shellDeclaresWriteOverridesOnlyWhenFlagIsOnAndDelegatesIntoTheEntity(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TimestampCreatedOnlyEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampCreatedOnlyEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, TimestampCreatedOnlyEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            Class<?> instantClass = Class.forName(Instant.class.getName(), false, loader);

            // writeCreatedAt is declared on the shell itself...
            Method writeCreatedAt =
                    shellClass.getDeclaredMethod(
                            "writeCreatedAt", kekropEntityInterface, instantClass);
            assertThat(writeCreatedAt).isNotNull();
            // ...while writeUpdatedAt is NOT: the flag is off, so this entity relies on
            // EntityAccess's
            // own no-op default instead of a generated override.
            assertThatThrownBy(() ->
                            shellClass.getDeclaredMethod(
                                    "writeUpdatedAt", kekropEntityInterface, instantClass))
                    .isInstanceOf(NoSuchMethodException.class);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();
            writeCreatedAt.invoke(shell, entity, Instant.EPOCH);
            assertThat(fieldValue(entityClass, entity, "kekropCreatedAt")).isEqualTo(Instant.EPOCH);
        }
    }

    // --- TableMeta contribution
    // ------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-TIMESTAMP-5.
    @Test
    @DisplayName(
            "the baked TableMeta.attributes() carries the created_at/updated_at AttributeMeta ONLY "
                    + "when the matching flag is on — TIMESTAMP, notNull, no reference, createdAtColumn/"
                    + "updatedAtColumn marked (never derived from the name alone)")
    void bakedTableMetaCarriesTheTimestampAttributesOnlyWhenTheFlagIsOn(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TimestampCreatedOnlyEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampCreatedOnlyEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, TimestampCreatedOnlyEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    (List<Object>)
                            Objects.requireNonNull(
                                    reflect(tableMeta, "attributes"),
                                    "TableMeta.attributes() must not reflect as null");

            Object createdAtAttribute = attributeNamed(attributes, "created_at");
            Object createdAtType = Objects.requireNonNull(reflect(createdAtAttribute, "type"));
            assertThat(((Enum<?>) createdAtType).name()).isEqualTo("TIMESTAMP");
            assertThat(reflect(createdAtAttribute, "length")).isEqualTo(-1);
            assertThat(reflect(createdAtAttribute, "precision")).isEqualTo(-1);
            assertThat(reflect(createdAtAttribute, "scale")).isEqualTo(-1);
            assertThat(reflect(createdAtAttribute, "notNull")).isEqualTo(true);
            assertThat(reflect(createdAtAttribute, "referenceTable")).isNull();
            assertThat(reflect(createdAtAttribute, "createdAtColumn")).isEqualTo(true);
            assertThat(reflect(createdAtAttribute, "updatedAtColumn")).isEqualTo(false);

            assertThatThrownBy(() -> attributeNamed(attributes, "updated_at"))
                    .isInstanceOf(AssertionError.class);
        }
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-5.
    @Test
    @DisplayName(
            "the reciprocal case — on/on carries BOTH AttributeMeta entries with their "
                    + "OWN createdAtColumn/updatedAtColumn marker set correctly (created_at: true/false; "
                    + "updated_at: false/true) — the prior test only ever exercised the createdAt-only fixture, "
                    + "never confirming the updated_at arm's own markers nor that the two stay independently "
                    + "correct on the SAME entity")
    void bakedTableMetaCarriesBothTimestampAttributesWithIndependentMarkersWhenBothFlagsAreOn(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TimestampBothFlagsEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampBothFlagsEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, TimestampBothFlagsEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    (List<Object>)
                            Objects.requireNonNull(
                                    reflect(tableMeta, "attributes"),
                                    "TableMeta.attributes() must not reflect as null");

            Object createdAtAttribute = attributeNamed(attributes, "created_at");
            assertThat(reflect(createdAtAttribute, "createdAtColumn")).isEqualTo(true);
            assertThat(reflect(createdAtAttribute, "updatedAtColumn")).isEqualTo(false);

            Object updatedAtAttribute = attributeNamed(attributes, "updated_at");
            assertThat(reflect(updatedAtAttribute, "createdAtColumn")).isEqualTo(false);
            assertThat(reflect(updatedAtAttribute, "updatedAtColumn")).isEqualTo(true);
        }
    }

    // --- the reserved-name ban reaches a donor-contributed name ------------

    // Pins DATABASE-HANDLER-TIMESTAMP-7, DATABASE-HANDLER-FLAGS-4.
    @Test
    @DisplayName(
            "a real engine run rejects an entity whose @TableSuperclass donor "
                    + "ALREADY contributes an attribute logically named 'created_at' while the entity itself sets "
                    + "@Table(createdAt = true) — the donor's resolved name is checked against the "
                    + "SUBCLASS's flags, so the build never bakes TWO AttributeMeta entries both named "
                    + "'created_at' into the SAME TableMeta.attributes(), exactly as the same-class-field guard "
                    + "ensures for the entity's own fields")
    void engineRunShouldRejectADonorContributedCreatedAtNameWhenTheEntityFlagIsOn(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, DonorCreatedAtNameCollisionEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .as(
                        "expected: the build fails, addressed by the entity's class name and the colliding "
                                + "'created_at' logical name, mirroring the same-class-field collision diagnostic — "
                                + "otherwise the build succeeds and TableMeta.attributes() silently carries "
                                + "two AttributeMeta entries both named 'created_at'")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(DonorCreatedAtNameCollisionEntity.class.getName())
                .hasMessageContaining("created_at");
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-7, DATABASE-HANDLER-FLAGS-4.
    @Test
    @DisplayName(
            "a THREE-LEVEL donor chain — the colliding 'created_at' field "
                    + "is declared on the GRANDPARENT donor, two hops above the subject entity, not the immediate "
                    + "one — is still rejected; pins that collectDonorChainAttributeInfos' recursion threads the "
                    + "subject's own flag into EVERY donor it visits, not only the immediate one")
    void engineRunShouldRejectAThreeLevelDonorChainCreatedAtCollision(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, AttributeDonorParent.class);
        copyCompiledClassInto(classesDir, ThreeLevelDonorCreatedAtNameCollisionEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .as(
                        "expected: rejected, addressed by the entity's class name and the colliding "
                                + "'created_at' logical name, even though the colliding field lives on the "
                                + "grandparent donor (AttributeDonorBase), not the immediate one "
                                + "(AttributeDonorParent)")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ThreeLevelDonorCreatedAtNameCollisionEntity.class.getName())
                .hasMessageContaining("created_at");
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-7, DATABASE-HANDLER-FLAGS-4.
    @Test
    @DisplayName(
            "the 'updated_at' arm of the donor-chain check — symmetric to "
                    + "the 'created_at' donor collision above — is rejected exactly the same way")
    void engineRunShouldRejectADonorContributedUpdatedAtNameWhenTheEntityFlagIsOn(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, AttributeDonorParent.class);
        copyCompiledClassInto(classesDir, DonorUpdatedAtNameCollisionEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .as(
                        "expected: rejected, addressed by the entity's class name and the colliding "
                                + "'updated_at' logical name")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(DonorUpdatedAtNameCollisionEntity.class.getName())
                .hasMessageContaining("updated_at");
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-7.
    @Test
    @DisplayName(
            "a donor-contributed 'created_at' name does NOT block the "
                    + "build when the SUBJECT entity's own createdAt flag is OFF (the default) — the "
                    + "AuditedItem-shaped case: a table merely reusing this column name for its own, unrelated "
                    + "purpose must stay legal")
    void engineRunShouldAllowADonorContributedCreatedAtNameWhenTheEntityFlagIsOff(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, DonorCreatedAtNameFlagOffEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(DonorCreatedAtNameFlagOffEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, DonorCreatedAtNameFlagOffEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    (List<Object>)
                            Objects.requireNonNull(
                                    reflect(tableMeta, "attributes"),
                                    "TableMeta.attributes() must not reflect as null");

            Object createdAtAttribute = attributeNamed(attributes, "created_at");
            assertThat(reflect(createdAtAttribute, "createdAtColumn"))
                    .as("donor-owned, not framework-owned")
                    .isEqualTo(false);
            long createdAtEntryCount = 0;
            for (Object attribute : attributes) {
                if ("created_at".equals(reflect(attribute, "name"))) {
                    createdAtEntryCount++;
                }
            }
            assertThat(createdAtEntryCount)
                    .as(
                            "exactly one 'created_at' entry — the donor's own; no "
                                    + "framework-owned shadow entry, since the flag is off (the entity's implicit "
                                    + "optimistic-locking 'version' attribute is also present in the list and is "
                                    + "unrelated to this count)")
                    .isEqualTo(1);
        }
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-7.
    @Test
    @DisplayName(
            "the donor path reads the RESOLVED logical name (via "
                    + "@Attribute.name()) — a donor field NOT literally named 'createdAt' still collides once its "
                    + "explicit name override resolves to 'created_at'")
    void engineRunShouldRejectADonorContributedExplicitlyNamedCreatedAt(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, DonorExplicitCreatedAtNameDonor.class);
        copyCompiledClassInto(classesDir, DonorExplicitCreatedAtNameCollisionEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .as(
                        "expected: rejected, even though the donor's own field is named 'stampedAt' — only its "
                                + "@Attribute.name() override resolves to the reserved 'created_at' logical name")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(DonorExplicitCreatedAtNameCollisionEntity.class.getName())
                .hasMessageContaining("created_at");
    }

    // --- Fixture / reflection helpers
    // -------------------------------------------------------------------

    @NotNull
    private static Class<?> loadShell(@NotNull URLClassLoader loader, @NotNull Class<?> entityType)
            throws Exception {
        return Class.forName(
                entityType.getPackageName() + "." + entityType.getSimpleName() + "KekropAccess",
                true,
                loader);
    }

    /** {@code entityType}'s own generated registrar — {@code
     * <Entity>KekropRegistrar}, same package as the entity. */
    @NotNull
    private static Class<?> loadRegistrar(
            @NotNull URLClassLoader loader, @NotNull Class<?> entityType) throws Exception {
        return Class.forName(
                entityType.getPackageName() + "." + entityType.getSimpleName() + "KekropRegistrar",
                true,
                loader);
    }

    /** Instantiates {@code registrarClass} and invokes its INSTANCE {@code registerAll}. */
    private static void invokeRegistrar(@NotNull Class<?> registrarClass) throws Exception {
        Object registrar = registrarClass.getDeclaredConstructor().newInstance();
        registrarClass.getMethod("registerAll").invoke(registrar);
    }

    @Nullable
    private static Object fieldValue(
            @NotNull Class<?> owner, @NotNull Object instance, @NotNull String fieldName)
            throws Exception {
        Field field = owner.getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(instance);
    }

    @Nullable
    private static Object invokeInstance(
            @NotNull Method method, @NotNull Object target, Object @NotNull ... args)
            throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    @Nullable
    private static Object reflect(@NotNull Object target, @NotNull String accessor)
            throws Exception {
        return target.getClass().getMethod(accessor).invoke(target);
    }

    @NotNull
    private static Object attributeNamed(
            @NotNull List<Object> attributes, @NotNull String logicalName) throws Exception {
        for (Object attribute : attributes) {
            if (logicalName.equals(reflect(attribute, "name"))) {
                return attribute;
            }
        }
        throw new AssertionError(
                "no AttributeMeta named '"
                        + logicalName
                        + "' found among "
                        + attributes.size()
                        + " attribute(s)");
    }

    @NotNull
    private static URLClassLoader freshLoaderFor(@NotNull Path classesDir) throws Exception {
        URL[] urls = {
            classesDir.toUri().toURL(),
            codeSourceUrl(KekropEntity.class),
            codeSourceUrl(EntityAccess.class),
        };
        return new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
    }

    @NotNull
    private static URL codeSourceUrl(@NotNull Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    @NotNull
    private Path copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
        return target;
    }
}
