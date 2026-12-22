package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredGhostColumnDonor;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredGhostColumnGrandparentDonor;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredOrderingEntity;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredOrderingGrandparentDonor;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredOrderingParentDonor;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredRedeclareEntity;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredSiblingEntityA;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredSiblingEntityB;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredThreeLevelEntity;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredThreeLevelGrandparentDonor;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredThreeLevelParentDonor;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredTwoLevelDonor;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredTwoLevelEntity;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredUniqueVariantEntity;
import org.kekrop.database.handler.fixture.IndexDonorDeclaredWhereVariantEntity;
import org.kekrop.engine.KekropEngine;

/**
 * The end-to-end oracle for — a {@code @TableSuperclass} donor DECLARING its own
 * {@link org.kekrop.database.Index @Index} entries via {@link org.kekrop.database.TableSuperclass#indexes}
 * (distinct from the entity-side case, which lets an ENTITY's own {@code @Index} name a
 * donor-CONTRIBUTED COLUMN — {@link TableHandlerAttributeInheritanceEngineIntegrationTest} — this test is
 * the donor declaring the INDEX itself): the index is materialized on every {@code @Table} subclass's own
 * table, reaching a two- and a three-level subclass; two unrelated entities sharing one donor each get
 * their own, independent copy; a subclass re-declaring the SAME definition collapses to exactly one; and a
 * donor's OWN {@code @Index.columns} is validated against its OWN visible chain at its OWN build,
 * failing the build with a named, donor-subject message when a named column does not exist there.
 * <p>
 * Driven through a real {@link KekropEngine} run over compiled {@code .class} fixtures, reflection-over-a-
 * fresh-classloader style, not shared across test classes (precedent: {@code
 * TableHandlerAttributeInheritanceEngineIntegrationTest}).
 * <p>
 * <b>{@code BytecodeAssertions} (mandatory, {@code qa/project_patterns.md}).</b> Every donor/entity
 * {@code .class} this test drives through the engine is verified with {@code BytecodeAssertions}
 * against the raw bytes on disk, BEFORE any reflective load.
 */
@DisplayName("a @TableSuperclass donor declaring its own @Index")
class TableHandlerDonorDeclaredIndexEngineIntegrationTest {

    // Pins DATABASE-HANDLER-INDEXES-1.
    @Test
    @DisplayName(
            "two-level chain: a donor's own @Index is materialized on its immediate @Table "
                    + "subclass's TableMeta")
    void twoLevelChainMaterializesTheDonorsOwnIndex(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, IndexDonorDeclaredTwoLevelDonor.class);
        copyCompiledClassInto(classesDir, IndexDonorDeclaredTwoLevelEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, IndexDonorDeclaredTwoLevelDonor.class);
        assertJvmValid(classesDir, IndexDonorDeclaredTwoLevelEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, IndexDonorDeclaredTwoLevelEntity.class);
        assertThat(indexes).hasSize(1);
        Object index = indexes.getFirst();
        assertThat(reflect(index, "columns")).isEqualTo(List.of("code"));
        assertThat(reflect(index, "unique")).isEqualTo(true);
        assertThat(reflect(index, "where")).isEqualTo("");
    }

    // Pins DATABASE-HANDLER-INDEXES-1, DATABASE-HANDLER-INDEXES-7.
    @Test
    @DisplayName(
            "three-level chain: a GRANDPARENT donor's own @Index still reaches a subclass TWO hops "
                    + "away, past a middle donor that contributes no index of its own")
    void threeLevelChainMaterializesTheGrandparentDonorsOwnIndex(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, IndexDonorDeclaredThreeLevelGrandparentDonor.class);
        copyCompiledClassInto(classesDir, IndexDonorDeclaredThreeLevelParentDonor.class);
        copyCompiledClassInto(classesDir, IndexDonorDeclaredThreeLevelEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, IndexDonorDeclaredThreeLevelGrandparentDonor.class);
        assertJvmValid(classesDir, IndexDonorDeclaredThreeLevelParentDonor.class);
        assertJvmValid(classesDir, IndexDonorDeclaredThreeLevelEntity.class);

        List<Object> indexes =
                tableMetaIndexes(classesDir, IndexDonorDeclaredThreeLevelEntity.class);
        assertThat(indexes).hasSize(1);
        Object index = indexes.getFirst();
        assertThat(reflect(index, "columns")).isEqualTo(List.of("code"));
        assertThat(reflect(index, "unique")).isEqualTo(false);
    }

    // Pins DATABASE-HANDLER-INDEXES-7.
    @Test
    @DisplayName(
            "two unrelated entities sharing one donor each get their OWN, independent copy of the "
                    + "donor's index — no cross-table object, no collision")
    void twoUnrelatedEntitiesSharingOneDonorEachGetTheirOwnIndex(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, IndexDonorDeclaredTwoLevelDonor.class);
        copyCompiledClassInto(classesDir, IndexDonorDeclaredSiblingEntityA.class);
        copyCompiledClassInto(classesDir, IndexDonorDeclaredSiblingEntityB.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, IndexDonorDeclaredTwoLevelDonor.class);
        assertJvmValid(classesDir, IndexDonorDeclaredSiblingEntityA.class);
        assertJvmValid(classesDir, IndexDonorDeclaredSiblingEntityB.class);

        List<Object> indexesA =
                tableMetaIndexes(classesDir, IndexDonorDeclaredSiblingEntityA.class);
        assertThat(indexesA).hasSize(1);
        assertThat(reflect(indexesA.getFirst(), "columns")).isEqualTo(List.of("code"));
        assertThat(reflect(indexesA.getFirst(), "unique")).isEqualTo(true);

        List<Object> indexesB =
                tableMetaIndexes(classesDir, IndexDonorDeclaredSiblingEntityB.class);
        assertThat(indexesB).hasSize(1);
        assertThat(reflect(indexesB.getFirst(), "columns")).isEqualTo(List.of("code"));
        assertThat(reflect(indexesB.getFirst(), "unique")).isEqualTo(true);
    }

    // Pins DATABASE-HANDLER-INDEXES-1.
    @Test
    @DisplayName(
            "an entity re-declaring the donor's own index (identical definition) collapses to "
                    + "EXACTLY ONE IndexMeta, not two — @Index carries no name, identity is by definition")
    void redeclaringTheDonorsIndexCollapsesToExactlyOne(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, IndexDonorDeclaredTwoLevelDonor.class);
        copyCompiledClassInto(classesDir, IndexDonorDeclaredRedeclareEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, IndexDonorDeclaredTwoLevelDonor.class);
        assertJvmValid(classesDir, IndexDonorDeclaredRedeclareEntity.class);

        List<Object> indexes =
                tableMetaIndexes(classesDir, IndexDonorDeclaredRedeclareEntity.class);
        assertThat(indexes).hasSize(1);
        assertThat(reflect(indexes.getFirst(), "columns")).isEqualTo(List.of("code"));
        assertThat(reflect(indexes.getFirst(), "unique")).isEqualTo(true);
    }

    // Pins DATABASE-HANDLER-INDEXES-2.
    @Test
    @DisplayName(
            "a donor's own @Index naming a column absent from the donor's OWN visible chain (its "
                    + "own fields plus its ancestor donors') fails the build at THIS donor's own dispatch, with "
                    + "the donor-subject existence-check message")
    void donorsOwnIndexOverAColumnAbsentFromItsOwnChainFailsTheBuild(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, IndexDonorDeclaredGhostColumnGrandparentDonor.class);
        copyCompiledClassInto(classesDir, IndexDonorDeclaredGhostColumnDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(IndexDonorDeclaredGhostColumnDonor.class.getName())
                .hasMessageContaining("@Index column 'ghost'")
                .hasMessageContaining(
                        "matches no @Attribute visible in this donor's @TableSuperclass chain");
    }

    // Pins DATABASE-HANDLER-INDEXES-1.
    @Test
    @DisplayName(
            "a unique and a non-unique index over the SAME columns do NOT collapse — unique() "
                    + "participates in identity")
    void uniqueAndNonUniqueIndexOverSameColumnsDoNotCollapse(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, IndexDonorDeclaredTwoLevelDonor.class);
        copyCompiledClassInto(classesDir, IndexDonorDeclaredUniqueVariantEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, IndexDonorDeclaredTwoLevelDonor.class);
        assertJvmValid(classesDir, IndexDonorDeclaredUniqueVariantEntity.class);

        List<Object> indexes =
                tableMetaIndexes(classesDir, IndexDonorDeclaredUniqueVariantEntity.class);
        assertThat(indexes).hasSize(2);
        assertThat(indexes)
                .extracting(i -> reflect(i, "unique"))
                .as(
                        "the donor's unique=true index and the entity's own unique=false index over the "
                                + "same column must both survive as distinct IndexMeta entries")
                .containsExactlyInAnyOrder(true, false);
        assertThat(indexes)
                .allSatisfy(i -> assertThat(reflect(i, "columns")).isEqualTo(List.of("code")));
    }

    // Pins DATABASE-HANDLER-INDEXES-1.
    @Test
    @DisplayName(
            "two indexes over the SAME columns and the SAME unique(), differing only by where(), "
                    + "do NOT collapse — where() participates in identity")
    void whereClauseParticipatesInIndexIdentity(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, IndexDonorDeclaredTwoLevelDonor.class);
        copyCompiledClassInto(classesDir, IndexDonorDeclaredWhereVariantEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, IndexDonorDeclaredTwoLevelDonor.class);
        assertJvmValid(classesDir, IndexDonorDeclaredWhereVariantEntity.class);

        List<Object> indexes =
                tableMetaIndexes(classesDir, IndexDonorDeclaredWhereVariantEntity.class);
        assertThat(indexes).hasSize(2);
        assertThat(indexes)
                .extracting(i -> reflect(i, "where"))
                .as(
                        "the donor's where=\"\" index and the entity's own where=\"code IS NOT NULL\" index, "
                                + "identical otherwise, must both survive as distinct IndexMeta entries")
                .containsExactlyInAnyOrder("", "code IS NOT NULL");
        assertThat(indexes)
                .allSatisfy(i -> {
                    assertThat(reflect(i, "columns")).isEqualTo(List.of("code"));
                    assertThat(reflect(i, "unique")).isEqualTo(true);
                });
    }

    // Pins DATABASE-HANDLER-INDEXES-1, DATABASE-HANDLER-META-7.
    @Test
    @DisplayName(
            "the merged index list preserves DECLARATION order — donor chain top-down (each "
                    + "donor's own array order), then this entity's own — never reordered")
    void mergedIndexListPreservesDeclarationOrder(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, IndexDonorDeclaredOrderingGrandparentDonor.class);
        copyCompiledClassInto(classesDir, IndexDonorDeclaredOrderingParentDonor.class);
        copyCompiledClassInto(classesDir, IndexDonorDeclaredOrderingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, IndexDonorDeclaredOrderingGrandparentDonor.class);
        assertJvmValid(classesDir, IndexDonorDeclaredOrderingParentDonor.class);
        assertJvmValid(classesDir, IndexDonorDeclaredOrderingEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, IndexDonorDeclaredOrderingEntity.class);
        assertThat(indexes).hasSize(4);
        List<List<String>> columnsInOrder = new java.util.ArrayList<>();
        for (Object index : indexes) {
            @SuppressWarnings("unchecked")
            List<String> columns = (List<String>) reflect(index, "columns");
            columnsInOrder.add(columns);
        }
        assertThat(columnsInOrder)
                .as(
                        "grandparent's own two (declared order), then parent's own, then this entity's own")
                .containsExactly(
                        List.of("col_a"), List.of("col_b"), List.of("col_c"), List.of("col_d"));
    }

    // --- Fixture / reflection / verification helpers
    // -----------------------------------------------------

    @NotNull
    private List<Object> tableMetaIndexes(@NotNull Path classesDir, @NotNull Class<?> entityType)
            throws Exception {
        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(entityType.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, entityType);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> indexes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "indexes"));
            return indexes;
        }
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

    @NotNull
    private static Object reflect(@NotNull Object target, @NotNull String accessor)
            throws Exception {
        return Objects.requireNonNull(target.getClass().getMethod(accessor).invoke(target));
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
     * qa/project_patterns.md}). Must run AFTER the engine pass, against the file it actually wrote.
     */
    private static void assertJvmValid(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        BytecodeAssertions.assertValid(
                Files.readAllBytes(classesDir.resolve(type.getName().replace('.', '/') + ".class")),
                classesDir);
    }
}
