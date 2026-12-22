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
import org.kekrop.database.handler.fixture.JsonbOpsOverTextEntity;
import org.kekrop.database.handler.fixture.TrgmIndexDonorBadDonor;
import org.kekrop.database.handler.fixture.TrgmIndexDonorBaseDonor;
import org.kekrop.database.handler.fixture.TrgmIndexDonorValidDonor;
import org.kekrop.database.handler.fixture.TrgmIndexDonorValidEntity;
import org.kekrop.database.handler.fixture.TrgmIndexOnBtreeEntity;
import org.kekrop.database.handler.fixture.TrgmIndexOverJsonbEntity;
import org.kekrop.database.handler.fixture.TrgmIndexOverLongEntity;
import org.kekrop.database.handler.fixture.TrgmIndexStringEntity;
import org.kekrop.database.handler.fixture.TrgmIndexTextEntity;
import org.kekrop.database.handler.fixture.TrgmIndexUniqueEntity;

/**
 * The end-to-end oracle for the {@code TRGM_OPS} operator class of a GIN {@link org.kekrop.database.Index
 * @Index}: a valid trigram index over STRING and TEXT columns builds, with or without a {@code where}
 * predicate, and carries its method and operator class into the baked {@code TableMeta}; a trigram index over
 * a column that is neither STRING nor TEXT, a JSONB operator class over a non-JSONB column, TRGM_OPS on a
 * BTREE index and a unique trigram GIN index each fail the build with an addressed error; a donor's own
 * indexes obey the same rules at the donor's own build.
 * <p>
 * Driven through a real {@link org.kekrop.engine.KekropEngine} run over compiled {@code .class} fixtures,
 * the style of {@link TableHandlerGinIndexEngineIntegrationTest}. Every woven {@code .class} is verified with
 * {@code BytecodeAssertions} before it is loaded.
 */
@DisplayName("@Index with method GIN and the TRGM_OPS operator class")
class TableHandlerTrgmIndexEngineIntegrationTest {

    // Pins DATABASE-HANDLER-INDEXES-11, DATABASE-ANNOTATION-6, DATABASE-ANNOTATION-18.
    @Test
    @DisplayName(
            "a GIN index with TRGM_OPS over a STRING column builds and bakes GIN with TRGM_OPS")
    void trgmIndexOverAStringColumnBuilds(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TrgmIndexStringEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, TrgmIndexStringEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, TrgmIndexStringEntity.class);
        assertThat(indexes).hasSize(1);
        assertThat(reflect(indexes.getFirst(), "columns")).isEqualTo(List.of("name"));
        assertThat(reflect(indexes.getFirst(), "unique")).isEqualTo(false);
        assertThat(String.valueOf(reflect(indexes.getFirst(), "method"))).isEqualTo("GIN");
        assertThat(String.valueOf(reflect(indexes.getFirst(), "operatorClass")))
                .isEqualTo("TRGM_OPS");
    }

    // Pins DATABASE-HANDLER-INDEXES-11, DATABASE-ANNOTATION-6, DATABASE-ANNOTATION-18.
    @Test
    @DisplayName(
            "GIN indexes with TRGM_OPS over a STRING plus TEXT column pair and, partial, over a TEXT "
                    + "column build and bake their columns, predicate, method and operator class")
    void trgmIndexesOverTextColumnsBuildWithAndWithoutAWherePredicate(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TrgmIndexTextEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, TrgmIndexTextEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, TrgmIndexTextEntity.class);
        assertThat(indexes).hasSize(2);
        assertThat(indexes)
                .extracting(i ->
                        reflect(i, "columns")
                                + "|"
                                + reflect(i, "where")
                                + "|"
                                + reflect(i, "method")
                                + "|"
                                + reflect(i, "operatorClass"))
                .containsExactlyInAnyOrder(
                        "[title, body]||GIN|TRGM_OPS", "[body]|body IS NOT NULL|GIN|TRGM_OPS");
    }

    // Pins DATABASE-HANDLER-INDEXES-13, DATABASE-ANNOTATION-12.
    @Test
    @DisplayName(
            "a GIN index with TRGM_OPS over a JSONB column fails the build, addressed by class, index "
                    + "columns, the offending column and its logical type")
    void trgmIndexOverAJsonbColumnFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TrgmIndexOverJsonbEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(TrgmIndexOverJsonbEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("GIN")
                .hasMessageContaining("'doc'")
                .hasMessageContaining("JSONB")
                .hasMessageNotContaining("column 'name'");
    }

    // Pins DATABASE-HANDLER-INDEXES-13, DATABASE-ANNOTATION-12.
    @Test
    @DisplayName(
            "a GIN index with TRGM_OPS over a LONG column fails the build, addressed by class, index "
                    + "columns, the offending column and its logical type")
    void trgmIndexOverALongColumnFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TrgmIndexOverLongEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(TrgmIndexOverLongEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("GIN")
                .hasMessageContaining("'counter'")
                .hasMessageContaining("LONG")
                .hasMessageNotContaining("column 'name'");
    }

    // Pins DATABASE-HANDLER-INDEXES-8, DATABASE-ANNOTATION-12.
    @Test
    @DisplayName(
            "a GIN index with an explicit JSONB_OPS over a STRING column and one with JSONB_PATH_OPS over "
                    + "a TEXT column each fail the build, together in one complete pass")
    void jsonbOperatorClassesOverTextColumnsFailTheBuild(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, JsonbOpsOverTextEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(JsonbOpsOverTextEntity.class.getName())
                .hasMessageContaining("2 violation(s)")
                .hasMessageContaining("label")
                .hasMessageContaining("STRING")
                .hasMessageContaining("body")
                .hasMessageContaining("TEXT");
    }

    // Pins DATABASE-HANDLER-INDEXES-10, DATABASE-ANNOTATION-12.
    @Test
    @DisplayName("TRGM_OPS on a BTREE index fails the build, addressed by class and index columns")
    void trgmOpsOnABtreeIndexFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TrgmIndexOnBtreeEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(TrgmIndexOnBtreeEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("TRGM_OPS")
                .hasMessageContaining("BTREE")
                .hasMessageContaining("name");
    }

    // Pins DATABASE-HANDLER-INDEXES-9, DATABASE-ANNOTATION-12.
    @Test
    @DisplayName(
            "a unique GIN index with TRGM_OPS fails the build on uniqueness alone, addressed by class and "
                    + "index columns")
    void uniqueTrgmGinIndexFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TrgmIndexUniqueEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(TrgmIndexUniqueEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("GIN")
                .hasMessageContaining("unique")
                .hasMessageContaining("name");
    }

    // Pins DATABASE-HANDLER-INDEXES-12, DATABASE-HANDLER-INDEXES-2, DATABASE-HANDLER-INDEXES-11,
    // DATABASE-HANDLER-INDEXES-13.
    @Test
    @DisplayName(
            "a donor's own TRGM_OPS GIN index over a STRING column contributed by an ancestor donor "
                    + "builds, and reaches the subclass with its method and operator class")
    void donorsOwnTrgmIndexResolvesItsColumnAgainstTheDonorChain(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TrgmIndexDonorBaseDonor.class);
        copyCompiledClassInto(classesDir, TrgmIndexDonorValidDonor.class);
        copyCompiledClassInto(classesDir, TrgmIndexDonorValidEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, TrgmIndexDonorBaseDonor.class);
        assertJvmValid(classesDir, TrgmIndexDonorValidDonor.class);
        assertJvmValid(classesDir, TrgmIndexDonorValidEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, TrgmIndexDonorValidEntity.class);
        assertThat(indexes).hasSize(1);
        assertThat(reflect(indexes.getFirst(), "columns")).isEqualTo(List.of("label"));
        assertThat(String.valueOf(reflect(indexes.getFirst(), "method"))).isEqualTo("GIN");
        assertThat(String.valueOf(reflect(indexes.getFirst(), "operatorClass")))
                .isEqualTo("TRGM_OPS");
    }

    // Pins DATABASE-HANDLER-INDEXES-12, DATABASE-HANDLER-INDEXES-13, DATABASE-HANDLER-INDEXES-9,
    // DATABASE-HANDLER-INDEXES-10.
    @Test
    @DisplayName(
            "a donor's own indexes breaking three TRGM_OPS rules fail the build at THIS donor's dispatch "
                    + "with one complete report")
    void donorsOwnTrgmViolationsFailTheBuildAtTheDonor(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TrgmIndexDonorBadDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(TrgmIndexDonorBadDonor.class.getName())
                .hasMessageContaining("3 violation(s)")
                .hasMessageContaining("doc")
                .hasMessageContaining("unique")
                .hasMessageContaining("BTREE");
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
