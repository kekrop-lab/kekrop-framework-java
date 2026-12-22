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
import org.kekrop.database.handler.fixture.GinIndexAllViolationsEntity;
import org.kekrop.database.handler.fixture.GinIndexDefaultOpsEntity;
import org.kekrop.database.handler.fixture.GinIndexDonorBadDonor;
import org.kekrop.database.handler.fixture.GinIndexDonorJsonbBaseDonor;
import org.kekrop.database.handler.fixture.GinIndexDonorValidDonor;
import org.kekrop.database.handler.fixture.GinIndexDonorValidEntity;
import org.kekrop.database.handler.fixture.GinIndexGhostColumnEntity;
import org.kekrop.database.handler.fixture.GinIndexIdentityEntity;
import org.kekrop.database.handler.fixture.GinIndexOverStringEntity;
import org.kekrop.database.handler.fixture.GinIndexPathOpsOnBtreeEntity;
import org.kekrop.database.handler.fixture.GinIndexPathOpsPartialEntity;
import org.kekrop.database.handler.fixture.GinIndexPlainBtreeEntity;
import org.kekrop.database.handler.fixture.GinIndexUniqueEntity;

/**
 * The end-to-end oracle for the GIN index method on {@link org.kekrop.database.Index @Index}: a valid GIN
 * index over a JSONB column builds with each operator class, with or without a {@code where} predicate, and
 * carries its method and operator class into the baked {@code TableMeta}; a GIN index over a non-JSONB
 * column, a unique GIN index and {@code JSONB_PATH_OPS} on a BTREE index each fail the build with an
 * addressed error, together in one complete report; a donor's own indexes obey the same rules at the donor's
 * own build.
 * <p>
 * Driven through a real {@link org.kekrop.engine.KekropEngine} run over compiled {@code .class} fixtures,
 * the style of {@link TableHandlerDonorDeclaredIndexEngineIntegrationTest}. Every woven {@code .class} is
 * verified with {@code BytecodeAssertions} before it is loaded.
 */
@DisplayName("@Index with method GIN and an operator class")
class TableHandlerGinIndexEngineIntegrationTest {

    // Pins DATABASE-HANDLER-INDEXES-11, DATABASE-ANNOTATION-6.
    @Test
    @DisplayName("a GIN index over a JSONB column builds and bakes GIN with the default JSONB_OPS")
    void ginIndexWithDefaultOperatorClassBuilds(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, GinIndexDefaultOpsEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, GinIndexDefaultOpsEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, GinIndexDefaultOpsEntity.class);
        assertThat(indexes).hasSize(1);
        assertThat(reflect(indexes.getFirst(), "columns")).isEqualTo(List.of("doc"));
        assertThat(reflect(indexes.getFirst(), "unique")).isEqualTo(false);
        assertThat(String.valueOf(reflect(indexes.getFirst(), "method"))).isEqualTo("GIN");
        assertThat(String.valueOf(reflect(indexes.getFirst(), "operatorClass")))
                .isEqualTo("JSONB_OPS");
    }

    // Pins DATABASE-HANDLER-INDEXES-11, DATABASE-ANNOTATION-6.
    @Test
    @DisplayName(
            "a partial GIN index (where predicate) with JSONB_PATH_OPS builds and bakes all five "
                    + "components")
    void partialGinIndexWithPathOpsBuilds(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, GinIndexPathOpsPartialEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, GinIndexPathOpsPartialEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, GinIndexPathOpsPartialEntity.class);
        assertThat(indexes).hasSize(1);
        assertThat(reflect(indexes.getFirst(), "columns")).isEqualTo(List.of("doc"));
        assertThat(reflect(indexes.getFirst(), "where")).isEqualTo("doc IS NOT NULL");
        assertThat(String.valueOf(reflect(indexes.getFirst(), "method"))).isEqualTo("GIN");
        assertThat(String.valueOf(reflect(indexes.getFirst(), "operatorClass")))
                .isEqualTo("JSONB_PATH_OPS");
    }

    // Pins DATABASE-HANDLER-INDEXES-11, DATABASE-ANNOTATION-6.
    @Test
    @DisplayName(
            "an @Index that sets neither method nor operatorClass bakes BTREE with JSONB_OPS, and so "
                    + "does an explicit BTREE with the default JSONB_OPS")
    void plainIndexBakesBtreeWithJsonbOps(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, GinIndexPlainBtreeEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, GinIndexPlainBtreeEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, GinIndexPlainBtreeEntity.class);
        assertThat(indexes).hasSize(2);
        assertThat(indexes)
                .allSatisfy(index -> {
                    assertThat(String.valueOf(reflect(index, "method"))).isEqualTo("BTREE");
                    assertThat(String.valueOf(reflect(index, "operatorClass")))
                            .isEqualTo("JSONB_OPS");
                });
    }

    // Pins DATABASE-HANDLER-INDEXES-1, DATABASE-ANNOTATION-14.
    @Test
    @DisplayName(
            "indexes over one column differing only in method or operator class do not collapse, "
                    + "while an explicit default operator class equals the implicit one")
    void methodAndOperatorClassParticipateInIndexIdentity(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, GinIndexIdentityEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, GinIndexIdentityEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, GinIndexIdentityEntity.class);
        assertThat(indexes)
                .extracting(i -> reflect(i, "method") + "/" + reflect(i, "operatorClass"))
                .containsExactly("BTREE/JSONB_OPS", "GIN/JSONB_OPS", "GIN/JSONB_PATH_OPS");
    }

    // Pins DATABASE-HANDLER-INDEXES-8, DATABASE-ANNOTATION-12.
    @Test
    @DisplayName(
            "a GIN index over a STRING column fails the build, addressed by class, index columns, the "
                    + "offending column and its logical type")
    void ginIndexOverANonJsonbColumnFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, GinIndexOverStringEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(GinIndexOverStringEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("GIN")
                .hasMessageContaining("label")
                .hasMessageContaining("STRING");
    }

    // Pins DATABASE-HANDLER-INDEXES-9, DATABASE-ANNOTATION-12.
    @Test
    @DisplayName(
            "a unique GIN index over a JSONB column fails the build, addressed by class and index columns")
    void uniqueGinIndexFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, GinIndexUniqueEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(GinIndexUniqueEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("GIN")
                .hasMessageContaining("unique")
                .hasMessageContaining("doc");
    }

    // Pins DATABASE-HANDLER-INDEXES-10, DATABASE-ANNOTATION-12.
    @Test
    @DisplayName(
            "JSONB_PATH_OPS on a BTREE index fails the build, addressed by class and index columns")
    void pathOpsOnABtreeIndexFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, GinIndexPathOpsOnBtreeEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(GinIndexPathOpsOnBtreeEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("JSONB_PATH_OPS")
                .hasMessageContaining("BTREE")
                .hasMessageContaining("doc");
    }

    // Pins DATABASE-HANDLER-INDEXES-8, DATABASE-HANDLER-INDEXES-9, DATABASE-HANDLER-INDEXES-10,
    // DATABASE-HANDLER-REPORTING-2.
    @Test
    @DisplayName(
            "the three index method violations of one entity are reported together in one complete "
                    + "pass")
    void allIndexMethodViolationsAreReportedInOnePass(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, GinIndexAllViolationsEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(GinIndexAllViolationsEntity.class.getName())
                .hasMessageContaining("3 violation(s)")
                .hasMessageContaining("label")
                .hasMessageContaining("unique")
                .hasMessageContaining("JSONB_PATH_OPS");
    }

    // Pins DATABASE-HANDLER-INDEXES-8, DATABASE-HANDLER-VALIDATION-9.
    @Test
    @DisplayName(
            "a GIN index over a column that matches no attribute is reported once, by the existence "
                    + "rule alone")
    void ginIndexOverAGhostColumnIsReportedOnlyByTheExistenceRule(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, GinIndexGhostColumnEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("@Index column 'ghost'")
                .hasMessageContaining(
                        "matches no @Attribute visible in this entity's @TableSuperclass chain");
    }

    // Pins DATABASE-HANDLER-INDEXES-12, DATABASE-HANDLER-INDEXES-2, DATABASE-HANDLER-INDEXES-11.
    @Test
    @DisplayName(
            "a donor's own GIN index over a JSONB column contributed by an ancestor donor builds, and "
                    + "reaches the subclass with its method and operator class")
    void donorsOwnGinIndexResolvesItsColumnAgainstTheDonorChain(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, GinIndexDonorJsonbBaseDonor.class);
        copyCompiledClassInto(classesDir, GinIndexDonorValidDonor.class);
        copyCompiledClassInto(classesDir, GinIndexDonorValidEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, GinIndexDonorJsonbBaseDonor.class);
        assertJvmValid(classesDir, GinIndexDonorValidDonor.class);
        assertJvmValid(classesDir, GinIndexDonorValidEntity.class);

        List<Object> indexes = tableMetaIndexes(classesDir, GinIndexDonorValidEntity.class);
        assertThat(indexes).hasSize(1);
        assertThat(reflect(indexes.getFirst(), "columns")).isEqualTo(List.of("doc"));
        assertThat(String.valueOf(reflect(indexes.getFirst(), "method"))).isEqualTo("GIN");
        assertThat(String.valueOf(reflect(indexes.getFirst(), "operatorClass")))
                .isEqualTo("JSONB_PATH_OPS");
    }

    // Pins DATABASE-HANDLER-INDEXES-12, DATABASE-HANDLER-INDEXES-8, DATABASE-HANDLER-INDEXES-9,
    // DATABASE-HANDLER-INDEXES-10.
    @Test
    @DisplayName(
            "a donor's own indexes breaking the three method rules fail the build at THIS donor's "
                    + "dispatch with one complete report")
    void donorsOwnIndexMethodViolationsFailTheBuildAtTheDonor(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, GinIndexDonorBadDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(GinIndexDonorBadDonor.class.getName())
                .hasMessageContaining("3 violation(s)")
                .hasMessageContaining("label")
                .hasMessageContaining("unique")
                .hasMessageContaining("JSONB_PATH_OPS");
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
