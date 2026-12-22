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
import org.kekrop.database.handler.fixture.UuidAllViolationsEntity;
import org.kekrop.database.handler.fixture.UuidColumnDonor;
import org.kekrop.database.handler.fixture.UuidColumnDonorEntity;
import org.kekrop.database.handler.fixture.UuidColumnEntity;
import org.kekrop.database.handler.fixture.UuidFieldWithOtherTypeEntity;
import org.kekrop.database.handler.fixture.UuidIndexDonor;
import org.kekrop.database.handler.fixture.UuidIndexDonorEntity;
import org.kekrop.database.handler.fixture.UuidIndexEntity;
import org.kekrop.database.handler.fixture.UuidOnStringFieldDonor;
import org.kekrop.database.handler.fixture.UuidOnStringFieldEntity;
import org.kekrop.database.handler.fixture.UuidWithLengthEntity;

// Pins DATABASE-TYPE-18, DATABASE-TYPE-13, DATABASE-TYPE-6, DATABASE-TYPE-19,
// DATABASE-HANDLER-INDEXES-18,
// DATABASE-HANDLER-VALIDATION-17, DATABASE-HANDLER-HYDRATION-3.
/**
 * The end-to-end oracle for {@code ColumnType.UUID} at build time: a {@code java.util.UUID} field of logical
 * type {@code UUID} builds on a {@code @Table} entity and on a {@code @TableSuperclass} donor, and bakes a
 * {@code UUID} attribute with no length; a {@code String} field declared {@code UUID}, a {@code UUID} field
 * declared as another logical type and a {@code length} on a {@code UUID} attribute each fail the build
 * with an addressed, complete report; a plain or unique B-tree index over a {@code UUID} column builds on an
 * entity and on a donor.
 * <p>
 * Driven through a real {@link org.kekrop.engine.KekropEngine} run over compiled {@code .class} fixtures,
 * the style of {@link TableHandlerGinIndexEngineIntegrationTest}. Every woven {@code .class} is verified
 * with {@code BytecodeAssertions} before it is loaded.
 */
@DisplayName("ColumnType.UUID at build time")
class TableHandlerUuidColumnEngineIntegrationTest {

    // Pins DATABASE-TYPE-18, DATABASE-TYPE-6, DATABASE-HANDLER-HYDRATION-3.
    @Test
    @DisplayName(
            "a java.util.UUID field with type = UUID builds on an entity and bakes UUID attributes, "
                    + "nullable and notNull, with no length, precision or scale")
    void uuidFieldBuildsOnAnEntity(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, UuidColumnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, UuidColumnEntity.class);

        List<Object> attributes = tableMetaList(classesDir, UuidColumnEntity.class, "attributes");
        Object token = attributeNamed(attributes, "token");
        Object owner = attributeNamed(attributes, "owner");
        assertThat(String.valueOf(reflect(token, "type"))).isEqualTo("UUID");
        assertThat(reflect(token, "notNull")).isEqualTo(false);
        assertThat(reflect(token, "length")).isEqualTo(-1);
        assertThat(reflect(token, "precision")).isEqualTo(-1);
        assertThat(reflect(token, "scale")).isEqualTo(-1);
        assertThat(String.valueOf(reflect(owner, "type"))).isEqualTo("UUID");
        assertThat(reflect(owner, "notNull")).isEqualTo(true);
    }

    // Pins DATABASE-TYPE-18, DATABASE-HANDLER-DONOR-1.
    @Test
    @DisplayName(
            "a java.util.UUID field with type = UUID builds on a donor, and the donated UUID column "
                    + "lands on the subclass's table")
    void uuidFieldBuildsOnADonor(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, UuidColumnDonor.class);
        copyCompiledClassInto(classesDir, UuidColumnDonorEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, UuidColumnDonor.class);
        assertJvmValid(classesDir, UuidColumnDonorEntity.class);

        List<Object> attributes =
                tableMetaList(classesDir, UuidColumnDonorEntity.class, "attributes");
        assertThat(String.valueOf(reflect(attributeNamed(attributes, "donated"), "type")))
                .isEqualTo("UUID");
    }

    // Pins DATABASE-TYPE-18, DATABASE-TYPE-13, DATABASE-HANDLER-VALIDATION-17.
    @Test
    @DisplayName(
            "a String field with type = UUID fails the build, addressed by class, field and the UUID type")
    void stringFieldWithUuidTypeFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, UuidOnStringFieldEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UuidOnStringFieldEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("field 'token'")
                .hasMessageContaining("UUID")
                .hasMessageContaining("String");
    }

    // Pins DATABASE-TYPE-18, DATABASE-TYPE-13, DATABASE-HANDLER-VALIDATION-17.
    @Test
    @DisplayName(
            "a java.util.UUID field with another ColumnType fails the build, addressed by class, field "
                    + "and both types")
    void uuidFieldWithAnotherColumnTypeFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, UuidFieldWithOtherTypeEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UuidFieldWithOtherTypeEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("field 'token'")
                .hasMessageContaining("STRING")
                .hasMessageContaining("UUID");
    }

    // Pins DATABASE-TYPE-18, DATABASE-TYPE-13, DATABASE-TYPE-3.
    @Test
    @DisplayName(
            "a length on a UUID attribute fails the build, addressed by class, field and parameter kind NONE")
    void lengthOnAUuidAttributeFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, UuidWithLengthEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UuidWithLengthEntity.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("field 'token'")
                .hasMessageContaining("length=10")
                .hasMessageContaining("ParameterKind.NONE");
    }

    // Pins DATABASE-TYPE-18, DATABASE-TYPE-13, DATABASE-HANDLER-REPORTING-2.
    @Test
    @DisplayName(
            "the three UUID violations of one entity are reported together in one complete pass")
    void allUuidViolationsAreReportedInOnePass(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, UuidAllViolationsEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UuidAllViolationsEntity.class.getName())
                .hasMessageContaining("3 violation(s)")
                .hasMessageContaining("field 'asText'")
                .hasMessageContaining("field 'asString'")
                .hasMessageContaining("field 'withLength'");
    }

    // Pins DATABASE-TYPE-18, DATABASE-TYPE-13.
    @Test
    @DisplayName("a String field with type = UUID on a donor fails the build at the donor")
    void stringFieldWithUuidTypeOnADonorFailsTheBuild(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, UuidOnStringFieldDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(UuidOnStringFieldDonor.class.getName())
                .hasMessageContaining("field 'token'")
                .hasMessageContaining("UUID");
    }

    // Pins DATABASE-HANDLER-INDEXES-18, DATABASE-HANDLER-INDEXES-1.
    @Test
    @DisplayName(
            "a plain and a unique B-tree index over a UUID column build on an entity and bake BTREE")
    void btreeIndexesOverUuidColumnsBuildOnAnEntity(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, UuidIndexEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, UuidIndexEntity.class);

        List<Object> indexes = tableMetaList(classesDir, UuidIndexEntity.class, "indexes");
        assertThat(indexes)
                .extracting(i ->
                        reflect(i, "columns")
                                + "/"
                                + reflect(i, "unique")
                                + "/"
                                + reflect(i, "method"))
                .containsExactlyInAnyOrder("[token]/false/BTREE", "[owner]/true/BTREE");
    }

    // Pins DATABASE-HANDLER-INDEXES-18, DATABASE-HANDLER-INDEXES-2.
    @Test
    @DisplayName(
            "a plain and a unique B-tree index over a UUID column build on a donor and reach the "
                    + "subclass's metadata")
    void btreeIndexesOverUuidColumnsBuildOnADonor(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, UuidIndexDonor.class);
        copyCompiledClassInto(classesDir, UuidIndexDonorEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, UuidIndexDonor.class);
        assertJvmValid(classesDir, UuidIndexDonorEntity.class);

        List<Object> indexes = tableMetaList(classesDir, UuidIndexDonorEntity.class, "indexes");
        assertThat(indexes)
                .extracting(i ->
                        reflect(i, "columns")
                                + "/"
                                + reflect(i, "unique")
                                + "/"
                                + reflect(i, "method"))
                .containsExactlyInAnyOrder("[token]/false/BTREE", "[owner]/true/BTREE");
    }

    // --- Fixture / reflection / verification helpers
    // -----------------------------------------------------

    @NotNull
    private List<Object> tableMetaList(
            @NotNull Path classesDir, @NotNull Class<?> entityType, @NotNull String accessor)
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
            List<Object> elements =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, accessor));
            return elements;
        }
    }

    @NotNull
    private static Object attributeNamed(@NotNull List<Object> attributes, @NotNull String name) {
        return attributes.stream()
                .filter(attribute -> name.equals(reflect(attribute, "name")))
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError(
                                "no baked attribute named '" + name + "' in " + attributes));
    }

    @NotNull
    private static Object reflect(@NotNull Object target, @NotNull String accessor) {
        try {
            return Objects.requireNonNull(target.getClass().getMethod(accessor).invoke(target));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(
                    "cannot read '" + accessor + "' of " + target.getClass().getName(), e);
        }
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
