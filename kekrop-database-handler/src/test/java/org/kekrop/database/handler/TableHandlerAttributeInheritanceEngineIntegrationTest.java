package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.handler.fixture.AttributeDonorBase;
import org.kekrop.database.handler.fixture.AttributeDonorEntity;
import org.kekrop.database.handler.fixture.AttributeDonorGrandchildEntity;
import org.kekrop.database.handler.fixture.AttributeDonorParent;
import org.kekrop.database.handler.fixture.DeepChainEntity;
import org.kekrop.database.handler.fixture.DeepChainLevel1Donor;
import org.kekrop.database.handler.fixture.DeepChainLevel2Donor;
import org.kekrop.database.handler.fixture.DeepChainLevel3Donor;
import org.kekrop.database.handler.fixture.DonorDuplicateNameDonor;
import org.kekrop.database.handler.fixture.DonorDuplicateNameEntity;
import org.kekrop.database.handler.fixture.DonorExtendingTableEntity;
import org.kekrop.database.handler.fixture.DonorGapEntity;
import org.kekrop.database.handler.fixture.DonorGapUnannotatedMiddle;
import org.kekrop.database.handler.fixture.DonorReservedNameCollisionDonor;
import org.kekrop.database.handler.fixture.GhostDonorForGapTolerance;
import org.kekrop.database.handler.fixture.IndexAndDuplicateNameAggregationEntity;
import org.kekrop.database.handler.fixture.IndexExplicitNameDonor;
import org.kekrop.database.handler.fixture.IndexExplicitNameEntity;
import org.kekrop.database.handler.fixture.IndexGhostColumnAcrossChainEntity;
import org.kekrop.database.handler.fixture.IndexJavaFieldNameNotOverrideEntity;
import org.kekrop.database.handler.fixture.IndexOnDonorColumnDonor;
import org.kekrop.database.handler.fixture.IndexOnDonorColumnEntity;
import org.kekrop.database.handler.fixture.IndexOverShadowingChainEntity;
import org.kekrop.database.handler.fixture.IndexThreeLevelEntity;
import org.kekrop.database.handler.fixture.IndexThreeLevelGrandparentDonor;
import org.kekrop.database.handler.fixture.IndexThreeLevelParentDonor;
import org.kekrop.database.handler.fixture.ShadowingCollisionEntity;
import org.kekrop.database.handler.fixture.ShadowingDonor;
import org.kekrop.database.handler.fixture.ShadowingOverrideEntity;
import org.kekrop.database.handler.fixture.SiblingEntityA;
import org.kekrop.database.handler.fixture.SiblingEntityB;
import org.kekrop.database.handler.fixture.TableSuperclassEntity;
import org.kekrop.database.handler.fixture.UnresolvableAncestorGapEntity;
import org.kekrop.engine.KekropEngine;

/**
 * The end-to-end oracle for — attribute inheritance via {@code @TableSuperclass}:
 * a donor is dispatched and woven in its own right ({@link TableSuperclassHandler}), an entity whose
 * immediate superclass is a donor composes rather than reaches (calls into the donor chain, never reaches
 * into its fields), and the four local validations each fail the build with a named message. Driven
 * through a real {@link KekropEngine} run over compiled {@code .class} fixtures (precedent: {@code
 * TableHandlerMappingGlueEngineIntegrationTest}); reflection-over-a-fresh-classloader style, not shared
 * across test classes, per that file's own precedent.
 * <p>
 * <b>{@code BytecodeAssertions} (mandatory, {@code qa/project_patterns.md}).</b> Every donor/entity pair
 * this test drives through the engine is verified with {@code BytecodeAssertions} against the raw
 * {@code .class} bytes on disk, BEFORE any reflective load — a class that adapter rejects is a failure
 * regardless of whether it happens to load.
 */
@DisplayName("TableHandler/TableSuperclassHandler attribute inheritance")
class TableHandlerAttributeInheritanceEngineIntegrationTest {

    // --- Two-level chain: AttributeDonorBase (donor) -> AttributeDonorEntity (@Table)
    // -------------------

    // Pins DATABASE-HANDLER-DONOR-3, DATABASE-HANDLER-META-7.
    @Test
    @DisplayName(
            "two-level chain: TableMeta carries BOTH the donor's own attribute (createdAt) and the "
                    + "entity's own (name), plus the implicit version — 3 attributes total")
    void twoLevelChainBakesTheFullTableMeta(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, AttributeDonorEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, AttributeDonorBase.class);
        assertJvmValid(classesDir, AttributeDonorEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(AttributeDonorEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, AttributeDonorEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "attributes"));
            assertThat(attributes).hasSize(3);
            assertThat(attributeNamed(attributes, "created_at")).isNotNull();
            assertThat(attributeNamed(attributes, "name")).isNotNull();
            assertThat(attributeNamed(attributes, "version")).isNotNull();
        }
    }

    // Pins DATABASE-HANDLER-DONOR-1, DATABASE-HANDLER-DONOR-2.
    @Test
    @DisplayName(
            "two-level chain: kekropFromRow (reached through the shell) hydrates the donor-declared "
                    + "PRIVATE createdAt field AND the entity's own name field from a real ResultSet")
    void twoLevelChainHydratesTheDonorDeclaredPrivateAttribute(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, AttributeDonorEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(AttributeDonorEntity.class.getName(), true, loader);
            Class<?> donorClass = Class.forName(AttributeDonorBase.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, AttributeDonorEntity.class);

            Instant createdAt = Instant.parse("2026-08-19T10:15:30Z");
            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 1L);
            columns.put("created_at", createdAt);
            columns.put("name", "Ada");
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Method fromRow = shellClass.getMethod("fromRow", ResultSet.class);
            Object entity = fromRow.invoke(shell, resultSet);

            assertThat(entity).isInstanceOf(entityClass);
            assertThat(fieldValue(donorClass, entity, "createdAt"))
                    .as(
                            "the donor's own PRIVATE field, written by the woven kekropHydrateAttributes chain")
                    .isEqualTo(createdAt);
            assertThat(fieldValue(entityClass, entity, "name")).isEqualTo("Ada");
        }
    }

    // Pins DATABASE-HANDLER-DONOR-2, DATABASE-HANDLER-HYDRATION-5.
    @Test
    @DisplayName(
            "two-level chain: the shell's attributeValue(entity, name) reads BOTH the donor-declared "
                    + "attribute and the entity's own — through the generated kekropAttributeValue override chain "
                    + "(entity delegates to super when its own fields don't match)")
    void twoLevelChainReadsTheDonorDeclaredAttributeThroughTheChain(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, AttributeDonorEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(AttributeDonorEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, AttributeDonorEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Instant createdAt = Instant.parse("2026-08-19T10:15:30Z");
            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 1L);
            columns.put("created_at", createdAt);
            columns.put("name", "Ada");
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Object entity =
                    shellClass.getMethod("fromRow", ResultSet.class).invoke(shell, resultSet);

            Method attributeValue =
                    shellClass.getMethod("attributeValue", kekropEntityInterface, String.class);
            assertThat(attributeValue.invoke(shell, entity, "created_at"))
                    .as(
                            "read through the chain — the entity's own kekropAttributeValue does not recognize "
                                    + "'created_at' and must delegate to super.kekropAttributeValue on the donor")
                    .isEqualTo(createdAt);
            assertThat(attributeValue.invoke(shell, entity, "name")).isEqualTo("Ada");

            assertThat(
                            entityClass
                                            .getDeclaredMethod("kekropAttributeValue", String.class)
                                            .getModifiers()
                                    & 0x4)
                    .as(
                            "PROTECTED (0x4), not PACKAGE_PRIVATE — Java requires an override to be at least as "
                                    + "visible as the donor's own protected declaration")
                    .isEqualTo(0x4);
        }
    }

    // --- Three-level chain: AttributeDonorBase -> AttributeDonorParent ->
    // AttributeDonorGrandchildEntity -

    // Pins DATABASE-HANDLER-DONOR-3.
    @Test
    @DisplayName(
            "three-level chain: TableMeta carries the grandparent donor's, the parent donor's AND the "
                    + "entity's own attributes, plus the implicit version — 4 attributes total")
    void threeLevelChainBakesTheFullTableMeta(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, AttributeDonorParent.class);
        copyCompiledClassInto(classesDir, AttributeDonorGrandchildEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, AttributeDonorBase.class);
        assertJvmValid(classesDir, AttributeDonorParent.class);
        assertJvmValid(classesDir, AttributeDonorGrandchildEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(AttributeDonorGrandchildEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, AttributeDonorGrandchildEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "attributes"));
            assertThat(attributes).hasSize(4);
            assertThat(attributeNamed(attributes, "created_at")).isNotNull();
            assertThat(attributeNamed(attributes, "updated_at")).isNotNull();
            assertThat(attributeNamed(attributes, "name")).isNotNull();
            assertThat(attributeNamed(attributes, "version")).isNotNull();
        }
    }

    // Pins DATABASE-HANDLER-DONOR-1, DATABASE-HANDLER-DONOR-2.
    @Test
    @DisplayName(
            "three-level chain: kekropFromRow hydrates ALL THREE classes' own fields through the "
                    + "two-hop super chain (entity -> parent donor -> grandparent donor)")
    void threeLevelChainHydratesEveryLevelsOwnField(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, AttributeDonorParent.class);
        copyCompiledClassInto(classesDir, AttributeDonorGrandchildEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(AttributeDonorGrandchildEntity.class.getName(), true, loader);
            Class<?> grandparentClass =
                    Class.forName(AttributeDonorBase.class.getName(), true, loader);
            Class<?> parentClass =
                    Class.forName(AttributeDonorParent.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, AttributeDonorGrandchildEntity.class);

            Instant createdAt = Instant.parse("2026-08-19T10:15:30Z");
            Instant updatedAt = Instant.parse("2026-08-19T11:00:00Z");
            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 1L);
            columns.put("created_at", createdAt);
            columns.put("updated_at", updatedAt);
            columns.put("name", "Ada");
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Object entity =
                    shellClass.getMethod("fromRow", ResultSet.class).invoke(shell, resultSet);

            assertThat(entity).isInstanceOf(entityClass);
            assertThat(fieldValue(grandparentClass, entity, "createdAt")).isEqualTo(createdAt);
            assertThat(fieldValue(parentClass, entity, "updatedAt")).isEqualTo(updatedAt);
            assertThat(fieldValue(entityClass, entity, "name")).isEqualTo("Ada");
        }
    }

    // Pins DATABASE-HANDLER-DONOR-2.
    @Test
    @DisplayName(
            "three-level chain: attributeValue(entity, name) reads all three levels' attributes "
                    + "through the two-hop kekropAttributeValue override chain")
    void threeLevelChainReadsEveryLevelsAttributeThroughTheChain(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, AttributeDonorParent.class);
        copyCompiledClassInto(classesDir, AttributeDonorGrandchildEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> shellClass = loadShell(loader, AttributeDonorGrandchildEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Instant createdAt = Instant.parse("2026-08-19T10:15:30Z");
            Instant updatedAt = Instant.parse("2026-08-19T11:00:00Z");
            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 1L);
            columns.put("created_at", createdAt);
            columns.put("updated_at", updatedAt);
            columns.put("name", "Ada");
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Object entity =
                    shellClass.getMethod("fromRow", ResultSet.class).invoke(shell, resultSet);

            Method attributeValue =
                    shellClass.getMethod("attributeValue", kekropEntityInterface, String.class);
            assertThat(attributeValue.invoke(shell, entity, "created_at")).isEqualTo(createdAt);
            assertThat(attributeValue.invoke(shell, entity, "updated_at")).isEqualTo(updatedAt);
            assertThat(attributeValue.invoke(shell, entity, "name")).isEqualTo("Ada");
        }
    }

    // --- Validation 1: a donor's own immediate superclass must not be @Table
    // --------------------------

    // Pins DATABASE-HANDLER-DONOR-4.
    @Test
    @DisplayName(
            "validation 1: a real engine run fails the build, addressed by the donor's class name and "
                    + "the offending @Table ancestor's, when a @TableSuperclass donor's IMMEDIATE superclass is "
                    + "itself @Table-annotated")
    void engineRunRejectsADonorExtendingATableClass(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TableSuperclassEntity.class);
        copyCompiledClassInto(classesDir, DonorExtendingTableEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(DonorExtendingTableEntity.class.getName())
                .hasMessageContaining(TableSuperclassEntity.class.getName())
                .hasMessageContaining("@Table-annotated");
    }

    // --- Validation 2: an unannotated class between a donor and this class
    // ------------------------------

    // Pins DATABASE-HANDLER-DONOR-4.
    @Test
    @DisplayName(
            "validation 2: a real engine run fails the build, addressed by the entity's class name, "
                    + "when an unannotated class sits BETWEEN a @TableSuperclass donor and this @Table entity")
    void engineRunRejectsAnUnannotatedGapBetweenDonorAndEntity(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, DonorGapUnannotatedMiddle.class);
        copyCompiledClassInto(classesDir, DonorGapEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(DonorGapEntity.class.getName())
                .hasMessageContaining(AttributeDonorBase.class.getName())
                .hasMessageContaining("unannotated");
    }

    // --- Validation 3: two attributes anywhere in the visible chain resolving to the same name
    // ----------

    // Pins DATABASE-HANDLER-DONOR-5, DATABASE-HANDLER-VALIDATION-10.
    @Test
    @DisplayName(
            "validation 3: a real engine run fails the build, addressed by both fields, when the "
                    + "entity's own attribute and its donor superclass's own attribute resolve to the SAME "
                    + "logical/column name")
    void engineRunRejectsADuplicateNameAcrossTheVisibleChain(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, DonorDuplicateNameDonor.class);
        copyCompiledClassInto(classesDir, DonorDuplicateNameEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(DonorDuplicateNameEntity.class.getName())
                .hasMessageContaining("shared_name")
                .hasMessageContaining("legacyName")
                .hasMessageContaining(DonorDuplicateNameDonor.class.getName());
    }

    // --- Validation 4: a donor member colliding with a reserved generated name
    // --------------------------

    // Pins DATABASE-HANDLER-DONOR-5.
    @Test
    @DisplayName(
            "validation 4: a real engine run fails the build, addressed by the donor's class name and "
                    + "the colliding member, when a @TableSuperclass donor declares a member colliding with a "
                    + "reserved kekrop-prefixed generated name — applies to a donor exactly as it does to an entity")
    void engineRunRejectsADonorMemberCollidingWithAReservedName(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, DonorReservedNameCollisionDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(DonorReservedNameCollisionDonor.class.getName())
                .hasMessageContaining("kekropId");
    }

    // --- four-level chain (donor <- donor <- donor <- entity) ---------------------------------

    // Pins DATABASE-HANDLER-DONOR-7.
    @Test
    @DisplayName(
            "four-level chain (three stacked donors + entity) bakes every level's attribute into "
                    + "TableMeta and hydrates/reads all four through the three-hop super chain — the shape where an "
                    + "over-eager unannotated-gap walk would show up")
    void fourLevelChainBakesAndRoundTripsEveryLevel(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, DeepChainLevel1Donor.class);
        copyCompiledClassInto(classesDir, DeepChainLevel2Donor.class);
        copyCompiledClassInto(classesDir, DeepChainLevel3Donor.class);
        copyCompiledClassInto(classesDir, DeepChainEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, DeepChainLevel1Donor.class);
        assertJvmValid(classesDir, DeepChainLevel2Donor.class);
        assertJvmValid(classesDir, DeepChainLevel3Donor.class);
        assertJvmValid(classesDir, DeepChainEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(DeepChainEntity.class.getName(), true, loader);
            Class<?> level1Class =
                    Class.forName(DeepChainLevel1Donor.class.getName(), true, loader);
            Class<?> level2Class =
                    Class.forName(DeepChainLevel2Donor.class.getName(), true, loader);
            Class<?> level3Class =
                    Class.forName(DeepChainLevel3Donor.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, DeepChainEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);
            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "attributes"));
            assertThat(attributes).hasSize(5); // fieldA, fieldB, fieldC, fieldD, version
            assertThat(attributeNamed(attributes, "field_a")).isNotNull();
            assertThat(attributeNamed(attributes, "field_b")).isNotNull();
            assertThat(attributeNamed(attributes, "field_c")).isNotNull();
            assertThat(attributeNamed(attributes, "field_d")).isNotNull();

            Class<?> shellClass = loadShell(loader, DeepChainEntity.class);
            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 1L);
            columns.put("field_a", "A");
            columns.put("field_b", "B");
            columns.put("field_c", "C");
            columns.put("field_d", "D");
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Object entity =
                    shellClass.getMethod("fromRow", ResultSet.class).invoke(shell, resultSet);

            assertThat(entity).isInstanceOf(entityClass);
            assertThat(fieldValue(level1Class, entity, "fieldA")).isEqualTo("A");
            assertThat(fieldValue(level2Class, entity, "fieldB")).isEqualTo("B");
            assertThat(fieldValue(level3Class, entity, "fieldC")).isEqualTo("C");
            assertThat(fieldValue(entityClass, entity, "fieldD")).isEqualTo("D");

            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            Method attributeValue =
                    shellClass.getMethod("attributeValue", kekropEntityInterface, String.class);
            assertThat(attributeValue.invoke(shell, entity, "field_a")).isEqualTo("A");
            assertThat(attributeValue.invoke(shell, entity, "field_b")).isEqualTo("B");
            assertThat(attributeValue.invoke(shell, entity, "field_c")).isEqualTo("C");
            assertThat(attributeValue.invoke(shell, entity, "field_d")).isEqualTo("D");
        }
    }

    // --- field-name map covers the donor chain ----------------------------------------------

    // Pins DATABASE-HANDLER-REGISTRAR-10.
    @Test
    @DisplayName(
            "the registrar's field-name map of an entity under a three-level @TableSuperclass donor chain "
                    + "holds every donor-declared Java field name mapped to its column, plus the entity's own, and "
                    + "never \"id\" (the map is built from the same chain list as TableMeta)")
    void fieldNamesMapCoversEveryDonorChainAttribute(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, DeepChainLevel1Donor.class);
        copyCompiledClassInto(classesDir, DeepChainLevel2Donor.class);
        copyCompiledClassInto(classesDir, DeepChainLevel3Donor.class);
        copyCompiledClassInto(classesDir, DeepChainEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(DeepChainEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, DeepChainEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            @SuppressWarnings("unchecked")
            Map<String, String> fieldNames =
                    (Map<String, String>)
                            entityRegistryClass
                                    .getMethod("fieldNamesOf", Class.class)
                                    .invoke(null, entityClass);

            assertThat(fieldNames)
                    .containsOnly(
                            Map.entry("fieldA", "field_a"),
                            Map.entry("fieldB", "field_b"),
                            Map.entry("fieldC", "field_c"),
                            Map.entry("fieldD", "field_d"));
            assertThat(fieldNames).doesNotContainKey("id");
        }
    }

    // --- two unrelated entities sharing one donor, woven exactly once -------------------------

    // Pins DATABASE-HANDLER-DONOR-7.
    @Test
    @DisplayName(
            "two unrelated entities extending the SAME donor in one engine run each get their own "
                    + "correct, independent TableMeta and hydration — the donor is woven exactly once, by its own "
                    + "dispatch, and neither entity's own field leaks into the other")
    void twoEntitiesSharingOneDonorAreBothWovenIndependently(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);
        copyCompiledClassInto(classesDir, SiblingEntityA.class);
        copyCompiledClassInto(classesDir, SiblingEntityB.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, AttributeDonorBase.class);
        assertJvmValid(classesDir, SiblingEntityA.class);
        assertJvmValid(classesDir, SiblingEntityB.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityAClass = Class.forName(SiblingEntityA.class.getName(), true, loader);
            Class<?> entityBClass = Class.forName(SiblingEntityB.class.getName(), true, loader);
            Class<?> registrarAClass = loadRegistrar(loader, SiblingEntityA.class);
            Class<?> registrarBClass = loadRegistrar(loader, SiblingEntityB.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);
            invokeRegistrar(registrarAClass);
            invokeRegistrar(registrarBClass);

            Object tableMetaA =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityAClass);
            @SuppressWarnings("unchecked")
            List<Object> attributesA =
                    (List<Object>) Objects.requireNonNull(reflect(tableMetaA, "attributes"));
            assertThat(attributesA).hasSize(3); // createdAt, labelA, version
            assertThat(attributeNamed(attributesA, "label_a")).isNotNull();
            assertThat(attributeNamed(attributesA, "created_at")).isNotNull();

            Object tableMetaB =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityBClass);
            @SuppressWarnings("unchecked")
            List<Object> attributesB =
                    (List<Object>) Objects.requireNonNull(reflect(tableMetaB, "attributes"));
            assertThat(attributesB).hasSize(3); // createdAt, labelB, version
            assertThat(attributeNamed(attributesB, "label_b")).isNotNull();
            assertThat(attributeNamed(attributesB, "created_at")).isNotNull();

            // Neither entity's own attribute leaked into the other's TableMeta.
            assertThatThrownBy(() -> attributeNamed(attributesA, "label_b"))
                    .isInstanceOf(AssertionError.class);
            assertThatThrownBy(() -> attributeNamed(attributesB, "label_a"))
                    .isInstanceOf(AssertionError.class);

            Class<?> shellAClass = loadShell(loader, SiblingEntityA.class);
            Class<?> shellBClass = loadShell(loader, SiblingEntityB.class);

            Map<String, Object> columnsA = new LinkedHashMap<>();
            columnsA.put("id", 1L);
            columnsA.put("created_at", Instant.parse("2026-08-19T09:00:00Z"));
            columnsA.put("label_a", "Alpha");
            Object entityA =
                    shellAClass
                            .getMethod("fromRow", ResultSet.class)
                            .invoke(
                                    shellAClass.getDeclaredConstructor().newInstance(),
                                    FakeResultSet.create(columnsA));
            assertThat(fieldValue(entityAClass, entityA, "labelA")).isEqualTo("Alpha");

            Map<String, Object> columnsB = new LinkedHashMap<>();
            columnsB.put("id", 2L);
            columnsB.put("created_at", Instant.parse("2026-08-19T09:05:00Z"));
            columnsB.put("label_b", "Beta");
            Object entityB =
                    shellBClass
                            .getMethod("fromRow", ResultSet.class)
                            .invoke(
                                    shellBClass.getDeclaredConstructor().newInstance(),
                                    FakeResultSet.create(columnsB));
            assertThat(fieldValue(entityBClass, entityB, "labelB")).isEqualTo("Beta");
        }
    }

    // --- shadowing — a subclass field sharing its Java name with a donor's own field ------------

    // Pins DATABASE-HANDLER-DONOR-5.
    @Test
    @DisplayName(
            "a subclass field sharing its Java name with the donor's own private field (legal Java "
                    + "shadowing, distinct fields) with an explicit @Attribute(name=...) override on one of them "
                    + "resolves to two DISTINCT columns, each correctly hydrated on its own declaring class — no "
                    + "silent mix-up between the two same-named fields")
    void shadowedFieldNameWithDistinctLogicalNamesMapsToTwoDistinctColumns(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, ShadowingDonor.class);
        copyCompiledClassInto(classesDir, ShadowingOverrideEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, ShadowingDonor.class);
        assertJvmValid(classesDir, ShadowingOverrideEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(ShadowingOverrideEntity.class.getName(), true, loader);
            Class<?> donorClass = Class.forName(ShadowingDonor.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, ShadowingOverrideEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);
            invokeRegistrar(registrarClass);

            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);
            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "attributes"));
            assertThat(attributes)
                    .hasSize(3); // donor's own "value", entity's own "value_override", version
            assertThat(attributeNamed(attributes, "value")).isNotNull();
            assertThat(attributeNamed(attributes, "value_override")).isNotNull();

            Class<?> shellClass = loadShell(loader, ShadowingOverrideEntity.class);
            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 1L);
            columns.put("value", "donor-string");
            columns.put("value_override", 42L);
            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Object entity =
                    shellClass
                            .getMethod("fromRow", ResultSet.class)
                            .invoke(shell, FakeResultSet.create(columns));

            // Each same-named field lands on ITS OWN declaring class with ITS OWN value/type — no
            // mix-up.
            assertThat(fieldValue(donorClass, entity, "value"))
                    .as("the donor's own private String field, distinct from the entity's own")
                    .isEqualTo("donor-string");
            assertThat(fieldValue(entityClass, entity, "value"))
                    .as(
                            "the entity's own private Long field, shadowing the donor's, distinct storage slot")
                    .isEqualTo(42L);

            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            Method attributeValue =
                    shellClass.getMethod("attributeValue", kekropEntityInterface, String.class);
            assertThat(attributeValue.invoke(shell, entity, "value")).isEqualTo("donor-string");
            assertThat(attributeValue.invoke(shell, entity, "value_override")).isEqualTo(42L);
        }
    }

    // Pins DATABASE-HANDLER-DONOR-5.
    @Test
    @DisplayName(
            "a subclass field sharing its Java name with the donor's own field WITHOUT an override "
                    + "resolves to the SAME default logical name and the visible-chain duplicate-name check "
                    + "(validation 3) must fire — shadowing must not let one field silently win over the other")
    void shadowedFieldNameWithNoOverrideCollidesOnTheDefaultLogicalName(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, ShadowingDonor.class);
        copyCompiledClassInto(classesDir, ShadowingCollisionEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(ShadowingCollisionEntity.class.getName())
                .hasMessageContaining("'value'")
                .hasMessageContaining(ShadowingDonor.class.getName());
    }

    // --- an unresolvable ancestor (outside this build) must not falsely trigger the gap check ---

    // Pins DATABASE-HANDLER-DONOR-4.
    @Test
    @DisplayName(
            "an entity whose superclass donor is genuinely unresolvable (outside this build AND "
                    + "outside the compile classpath, simulating a not-yet-built dependency module) builds "
                    + "successfully with only its own attribute — the NEW gap walk must apply the SAME "
                    + "tri-state tolerance the pre-existing walk already established, never a false "
                    + "positive on legal code")
    void unresolvableAncestorDonorDoesNotFalselyTriggerTheGapCheck(@TempDir Path classesDir)
            throws Exception {
        // GhostDonorForGapTolerance.class is DELIBERATELY never copied AND hidden from the
        // classpath
        // fallback below — simulating an ancestor genuinely outside this build (precedent:
        // TransitiveBaseEntity in the harness). Since the real ancestor is unreachable at runtime
        // by construction, this test verifies through the Class-File API directly (never a
        // ClassLoader) — loading the
        // written class through any loader that also lacks the ancestor would itself
        // NoClassDefFoundError,
        // which would prove nothing about THIS handler's own tri-state tolerance.
        copyCompiledClassInto(classesDir, UnresolvableAncestorGapEntity.class);

        assertThatCode(() ->
                        EngineTestClassLoaders.runEngine(
                                classesDir, hidingAncestors(GhostDonorForGapTolerance.class)))
                .as(
                        "an unresolvable ancestor must never fail the build — 'not proven' is not a violation")
                .doesNotThrowAnyException();
        assertJvmValid(classesDir, UnresolvableAncestorGapEntity.class);

        java.lang.classfile.ClassModel entityModel =
                readClassModel(classesDir, UnresolvableAncestorGapEntity.class);
        assertThat(entityModel.fields().stream().map(f -> f.fieldName().stringValue()))
                .as(
                        "only the entity's own field plus the framework-owned id/version backing fields — "
                                + "nothing copied in from the unresolvable ancestor")
                .containsExactlyInAnyOrder("ownField", "kekropId", "kekropVersion");
        java.lang.classfile.MethodModel attributeValueMethod =
                entityModel.methods().stream()
                        .filter(m ->
                                m.methodName()
                                        .stringValue()
                                        .equals(TableHandler.KEKROP_ATTRIBUTE_VALUE_METHOD))
                        .findFirst()
                        .orElseThrow();
        assertThat(attributeValueMethod.flags().has(java.lang.reflect.AccessFlag.PROTECTED))
                .as(
                        "PROTECTED would mean this entity recognized a donor superclass to chain into — it must "
                                + "NOT, since the ancestor could not be resolved at all (package-private, unchanged)")
                .isFalse();
    }

    @NotNull
    private static java.lang.classfile.ClassModel readClassModel(
            @NotNull Path classesDir, @NotNull Class<?> type) throws Exception {
        Path classFile = classesDir.resolve(type.getName().replace('.', '/') + ".class");
        return java.lang.classfile.ClassFile.of().parse(Files.readAllBytes(classFile));
    }

    @NotNull
    private java.net.URLClassLoader hidingAncestors(@NotNull Class<?>... ancestors) {
        return new AncestorHidingClassLoader(getClass().getClassLoader(), ancestors);
    }

    /**
     * Delegates every resource lookup to its parent EXCEPT for the {@code .class} resource of each
     * caller-supplied {@code hidden} class, which it always reports absent — the same shape the real
     * walks see for an ancestor genuinely outside both {@code classesDir} and the real compile classpath
     * (classpath fallback would otherwise find these ancestors on this JVM's own test
     * classpath, since they are ordinary compiled test-fixture classes, not a real out-of-project
     * dependency). Precedent: {@code TableHandlerUnresolvedHierarchyWarnEngineIntegrationTest}'s identical
     * idiom for the walk.
     */
    private static final class AncestorHidingClassLoader extends java.net.URLClassLoader {
        @NotNull private final java.util.Set<String> hiddenResources;

        AncestorHidingClassLoader(@NotNull ClassLoader parent, @NotNull Class<?>... hidden) {
            super(new java.net.URL[0], parent);
            java.util.Set<String> resources = new java.util.HashSet<>();
            for (Class<?> type : hidden) {
                resources.add(type.getName().replace('.', '/') + ".class");
            }
            this.hiddenResources = java.util.Set.copyOf(resources);
        }

        @Override
        public URL getResource(String name) {
            if (hiddenResources.contains(name)) {
                return null;
            }
            return super.getResource(name);
        }
    }

    // --- dispatch/discovery-order independence ---------------------------------------------------

    // Pins DATABASE-HANDLER-DONOR-7.
    @Test
    @DisplayName(
            "the SAME two-level chain, with the entity's .class file copied into classesDir BEFORE "
                    + "the donor's (reversed discovery order), builds and hydrates identically to the normal order "
                    + "— the design's claim that dispatch order is irrelevant")
    void reversedDiscoveryOrderProducesTheSameResultAsNormalOrder(@TempDir Path classesDir)
            throws Exception {
        // Entity copied FIRST, donor SECOND — the reverse of every other test in this class.
        copyCompiledClassInto(classesDir, AttributeDonorEntity.class);
        copyCompiledClassInto(classesDir, AttributeDonorBase.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, AttributeDonorBase.class);
        assertJvmValid(classesDir, AttributeDonorEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(AttributeDonorEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, AttributeDonorEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);
            invokeRegistrar(registrarClass);

            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);
            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "attributes"));
            assertThat(attributes).hasSize(3);
            assertThat(attributeNamed(attributes, "created_at")).isNotNull();
            assertThat(attributeNamed(attributes, "name")).isNotNull();

            Class<?> donorClass = Class.forName(AttributeDonorBase.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, AttributeDonorEntity.class);
            Instant createdAt = Instant.parse("2026-08-19T12:00:00Z");
            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 1L);
            columns.put("created_at", createdAt);
            columns.put("name", "Reversed");
            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Object entity =
                    shellClass
                            .getMethod("fromRow", ResultSet.class)
                            .invoke(shell, FakeResultSet.create(columns));

            assertThat(fieldValue(donorClass, entity, "createdAt")).isEqualTo(createdAt);
            assertThat(fieldValue(entityClass, entity, "name")).isEqualTo("Reversed");
        }
    }

    // --- Scope addition 6 (mid-run): @Index.columns accepts a chain-contributed column ------

    // Pins DATABASE-HANDLER-INDEXES-3, DATABASE-HANDLER-VALIDATION-9.
    @Test
    @DisplayName(
            "scope addition 6: an @Index over a donor-contributed column (one-hop chain) builds and "
                    + "bakes the expected TableMeta index")
    void indexOverAOneHopDonorContributedColumnBuildsAndBakesTheIndex(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, IndexOnDonorColumnDonor.class);
        copyCompiledClassInto(classesDir, IndexOnDonorColumnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, IndexOnDonorColumnDonor.class);
        assertJvmValid(classesDir, IndexOnDonorColumnEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(IndexOnDonorColumnEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, IndexOnDonorColumnEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> indexes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "indexes"));
            assertThat(indexes).hasSize(1);
            Object index = indexes.getFirst();
            assertThat(reflect(index, "columns")).isEqualTo(List.of("code"));
            assertThat(reflect(index, "unique")).isEqualTo(true);
        }
    }

    // Pins DATABASE-HANDLER-INDEXES-3, DATABASE-HANDLER-VALIDATION-9.
    @Test
    @DisplayName(
            "scope addition 6: an @Index over a donor-contributed column TWO hops away (three-level "
                    + "chain) builds and bakes the expected TableMeta index")
    void indexOverATwoHopDonorContributedColumnBuildsAndBakesTheIndex(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, IndexThreeLevelGrandparentDonor.class);
        copyCompiledClassInto(classesDir, IndexThreeLevelParentDonor.class);
        copyCompiledClassInto(classesDir, IndexThreeLevelEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, IndexThreeLevelGrandparentDonor.class);
        assertJvmValid(classesDir, IndexThreeLevelParentDonor.class);
        assertJvmValid(classesDir, IndexThreeLevelEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(IndexThreeLevelEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, IndexThreeLevelEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> indexes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "indexes"));
            assertThat(indexes).hasSize(1);
            Object index = indexes.getFirst();
            assertThat(reflect(index, "columns")).isEqualTo(List.of("code"));
            assertThat(reflect(index, "unique")).isEqualTo(false);
        }
    }

    // Pins DATABASE-HANDLER-INDEXES-3, DATABASE-HANDLER-VALIDATION-9.
    @Test
    @DisplayName(
            "scope addition 6: an @Index naming a column absent from the WHOLE visible chain still "
                    + "fails the build, with the widened existence-check message")
    void indexOverAColumnAbsentFromTheWholeChainStillFails(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, IndexOnDonorColumnDonor.class);
        copyCompiledClassInto(classesDir, IndexGhostColumnAcrossChainEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(IndexGhostColumnAcrossChainEntity.class.getName())
                .hasMessageContaining("@Index column 'ghost'")
                .hasMessageContaining(
                        "matches no @Attribute visible in this entity's @TableSuperclass chain");
    }

    // --- the explicit-name path the earlier fixtures never distinguished ----

    // Pins DATABASE-HANDLER-INDEXES-3, DATABASE-HANDLER-VALIDATION-9.
    @Test
    @DisplayName(
            "an @Index naming a donor's column by its EXPLICIT @Attribute.name() "
                    + "override — distinct from the Java field name it decorates — builds and bakes the index")
    void indexOverADonorColumnNamedByItsExplicitOverrideBuildsAndBakesTheIndex(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, IndexExplicitNameDonor.class);
        copyCompiledClassInto(classesDir, IndexExplicitNameEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, IndexExplicitNameDonor.class);
        assertJvmValid(classesDir, IndexExplicitNameEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(IndexExplicitNameEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, IndexExplicitNameEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> indexes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "indexes"));
            assertThat(indexes).hasSize(1);
            assertThat(reflect(indexes.getFirst(), "columns")).isEqualTo(List.of("explicit_col"));
        }
    }

    // Pins DATABASE-HANDLER-INDEXES-3, DATABASE-HANDLER-VALIDATION-9.
    @Test
    @DisplayName(
            "an @Index naming a donor's column by the Java field name it decorates — "
                    + "NOT the explicit @Attribute.name() override that actually resolves — still fails the build")
    void indexOverADonorColumnNamedByTheJavaFieldNameInsteadOfTheOverrideStillFails(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, IndexExplicitNameDonor.class);
        copyCompiledClassInto(classesDir, IndexJavaFieldNameNotOverrideEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(IndexJavaFieldNameNotOverrideEntity.class.getName())
                .hasMessageContaining("@Index column 'raw_field_name'")
                .hasMessageContaining(
                        "matches no @Attribute visible in this entity's @TableSuperclass chain");
    }

    // Pins DATABASE-HANDLER-INDEXES-3.
    @Test
    @DisplayName(
            "a multi-column @Index spanning a donor's own column (reached PAST a "
                    + "Java-name shadow) and this entity's own overridden column both build and bake correctly")
    void indexSpanningAShadowedDonorColumnAndTheEntitysOwnColumnBuildsAndBakesTheIndex(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ShadowingDonor.class);
        copyCompiledClassInto(classesDir, IndexOverShadowingChainEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, ShadowingDonor.class);
        assertJvmValid(classesDir, IndexOverShadowingChainEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(IndexOverShadowingChainEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, IndexOverShadowingChainEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> indexes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "indexes"));
            assertThat(indexes).hasSize(1);
            assertThat(reflect(indexes.getFirst(), "columns"))
                    .isEqualTo(List.of("value", "value_shadowed_override"));
        }
    }

    // Pins DATABASE-HANDLER-REPORTING-2.
    @Test
    @DisplayName(
            "two violations of DIFFERENT kinds on the same entity — a ghost @Index "
                    + "column AND a chain-wide duplicate logical name — both surface in ONE thrown exception, "
                    + "proving the moved index check does not short-circuit or swallow the other")
    void twoUnrelatedViolationsOnTheSameEntityAreBothReportedTogether(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, ShadowingDonor.class);
        copyCompiledClassInto(classesDir, IndexAndDuplicateNameAggregationEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(IndexAndDuplicateNameAggregationEntity.class.getName())
                // the ghost @Index-column violation
                .hasMessageContaining("@Index column 'ghost_column'")
                .hasMessageContaining(
                        "matches no @Attribute visible in this entity's @TableSuperclass chain")
                // the chain-wide duplicate-logical-name violation (validation 3)
                .hasMessageContaining("resolves to the logical attribute name 'value'")
                .hasMessageContaining(ShadowingDonor.class.getName());
    }

    // --- Fixture / reflection / verification helpers
    // -----------------------------------------------------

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

    /**
     * Reads {@code type}'s ENGINE-REWRITTEN {@code .class} bytes off {@code classesDir} and verifies them
     * with {@code BytecodeAssertions} against the JVM specification, asserting an empty report —
     * mandatory before loading generated bytecode via a custom {@code ClassLoader} ({@code
     * qa/project_patterns.md}). Must run AFTER the engine pass, against the file it actually wrote —
     * verifying the pre-engine-rewrite input would prove nothing about the generated members.
     */
    private static void assertJvmValid(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        BytecodeAssertions.assertValid(
                Files.readAllBytes(classesDir.resolve(type.getName().replace('.', '/') + ".class")),
                classesDir);
    }
}
