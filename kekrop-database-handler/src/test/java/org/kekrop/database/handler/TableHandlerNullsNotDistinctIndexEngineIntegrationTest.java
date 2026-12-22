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
import org.kekrop.database.handler.fixture.NullsNotDistinctDonorBadDonor;
import org.kekrop.database.handler.fixture.NullsNotDistinctDonorValidDonor;
import org.kekrop.database.handler.fixture.NullsNotDistinctDonorValidEntity;
import org.kekrop.database.handler.fixture.NullsNotDistinctOnGinEntity;
import org.kekrop.database.handler.fixture.NullsNotDistinctValidEntity;
import org.kekrop.database.handler.fixture.NullsNotDistinctWithoutUniqueEntity;

/**
 * The end-to-end oracle for {@code @Index.nullsNotDistinct}: a unique B-tree index with the flag builds, with
 * or without a {@code where} predicate, for an entity and for a donor, and carries the flag into the baked
 * {@code TableMeta}; the flag without {@code unique} and the flag on a GIN index each fail the build with an
 * addressed error, in one complete report, for an entity and at a donor's own build.
 * <p>
 * Driven through a real {@link org.kekrop.engine.KekropEngine} run over compiled {@code .class} fixtures,
 * the style of {@link TableHandlerGinIndexEngineIntegrationTest}. Every woven {@code .class} is verified with
 * {@code BytecodeAssertions} before it is loaded.
 */
@DisplayName("@Index with nullsNotDistinct")
class TableHandlerNullsNotDistinctIndexEngineIntegrationTest {

    // Pins DATABASE-HANDLER-INDEXES-14, DATABASE-ANNOTATION-19, DATABASE-CORE-METADATA-13.
    @Test
    @DisplayName(
            "unique B-tree indexes with the flag build and bake it, with and without a where predicate; "
                    + "an index without the flag bakes false; a re-declared flagged index collapses")
    void flaggedUniqueBtreeIndexesBuildAndBakeTheFlag(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, NullsNotDistinctValidEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, NullsNotDistinctValidEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, NullsNotDistinctValidEntity.class);
        assertThat(indexes)
                .extracting(i ->
                        reflect(i, "columns")
                                + "/"
                                + reflect(i, "unique")
                                + "/"
                                + reflect(i, "where")
                                + "/"
                                + reflect(i, "method")
                                + "/"
                                + reflect(i, "nullsNotDistinct"))
                .containsExactly(
                        "[email]/true//BTREE/true",
                        "[email, tenant]/true/tenant IS NOT NULL/BTREE/true",
                        "[email]/true//BTREE/false",
                        "[tenant]/false//BTREE/false");
    }

    // Pins DATABASE-HANDLER-INDEXES-14, DATABASE-HANDLER-INDEXES-1, DATABASE-ANNOTATION-19.
    @Test
    @DisplayName(
            "a donor's own unique index with the flag builds and reaches the subclass table with the flag, "
                    + "beside the donor's plain unique index over the same column")
    void donorsFlaggedUniqueIndexReachesTheSubclassWithTheFlag(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, NullsNotDistinctDonorValidDonor.class);
        copyCompiledClassInto(classesDir, NullsNotDistinctDonorValidEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, NullsNotDistinctDonorValidDonor.class);
        assertJvmValid(classesDir, NullsNotDistinctDonorValidEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, NullsNotDistinctDonorValidEntity.class);
        assertThat(indexes)
                .extracting(i ->
                        reflect(i, "columns")
                                + "/"
                                + reflect(i, "unique")
                                + "/"
                                + reflect(i, "nullsNotDistinct"))
                .containsExactly("[email]/true/true", "[email]/true/false");
    }

    // Pins DATABASE-HANDLER-INDEXES-15, DATABASE-ANNOTATION-12.
    @Test
    @DisplayName(
            "nullsNotDistinct without unique fails the build, addressed by class and index columns")
    void flagWithoutUniqueFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, NullsNotDistinctWithoutUniqueEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(NullsNotDistinctWithoutUniqueEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("email");
    }

    // Pins DATABASE-HANDLER-INDEXES-16, DATABASE-HANDLER-INDEXES-9, DATABASE-ANNOTATION-12.
    @Test
    @DisplayName(
            "nullsNotDistinct on a unique GIN index fails the build once for the unique GIN rule and "
                    + "once for the flag on GIN, addressed by class and index columns")
    void flagOnAGinIndexFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, NullsNotDistinctOnGinEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(NullsNotDistinctOnGinEntity.class.getName())
                .hasMessageContaining("2 violation(s)")
                .hasMessageContaining("GIN")
                .hasMessageContaining("doc");
    }

    // Pins DATABASE-HANDLER-INDEXES-12, DATABASE-HANDLER-INDEXES-15, DATABASE-HANDLER-INDEXES-16,
    // DATABASE-HANDLER-INDEXES-2.
    @Test
    @DisplayName(
            "a donor's own indexes breaking the nullsNotDistinct rules fail the build at THIS donor's "
                    + "dispatch with one complete report")
    void donorsFlagViolationsFailTheBuildAtTheDonor(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, NullsNotDistinctDonorBadDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(NullsNotDistinctDonorBadDonor.class.getName())
                .hasMessageContaining("3 violation(s)")
                .hasMessageContaining("email")
                .hasMessageContaining("doc");
    }

    // --- Fixture / reflection / verification helpers
    // -----------------------------------------------------

    @NotNull
    private List<Object> tableMetaIndexes(@NotNull Path classesDir, @NotNull Class<?> entityType)
            throws Exception {
        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(entityType.getName(), true, loader);
            Class<?> registrarClass =
                    Class.forName(
                            entityType.getPackageName()
                                    + "."
                                    + entityType.getSimpleName()
                                    + "KekropRegistrar",
                            true,
                            loader);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            Object registrar = registrarClass.getDeclaredConstructor().newInstance();
            registrarClass.getMethod("registerAll").invoke(registrar);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> indexes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "indexes"));
            return indexes;
        }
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

    private void copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            Files.copy(in, target);
        }
    }

    /**
     * Verifies {@code type}'s engine-rewritten {@code .class} bytes with {@code BytecodeAssertions}; must run
     * after the engine pass, before any reflective load.
     */
    private static void assertJvmValid(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        BytecodeAssertions.assertValid(
                Files.readAllBytes(classesDir.resolve(type.getName().replace('.', '/') + ".class")),
                classesDir);
    }
}
