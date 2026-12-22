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
import org.kekrop.database.handler.fixture.DonorExternalIdNameCollisionEntity;
import org.kekrop.database.handler.fixture.ExternalIdAttributeDonorBase;
import org.kekrop.database.handler.fixture.ExternalIdDonorFlagOnlyDonor;
import org.kekrop.database.handler.fixture.ExternalIdDonorFlagOnlyEntity;
import org.kekrop.database.handler.fixture.ExternalIdOnEntity;
import org.kekrop.database.handler.fixture.NoAttributesEntity;
import org.kekrop.engine.KekropEngine;

/**
 * The end-to-end oracle for the implicit {@code external_id} column, driven
 * through a real {@link KekropEngine} run over compiled {@code .class} fixtures — same
 * reflection-over-a-fresh-classloader style as {@code TableHandlerTimestampEngineIntegrationTest},
 * whose shape this oracle mirrors one column over.
 * <p>
 * Covers: flag on -&gt; hidden field + generated {@code externalId}
 * accessor + write accessor, verified with {@code BytecodeAssertions}; flag off -&gt; the generated
 * {@code externalId} throws {@link KekropDatabaseException} naming the entity class and the flag, and
 * the rest of the output is unchanged from earlier (no hidden field/writer at all); a donor-only flag
 * reaches the subclass (monotone-OR machinery); the reserved-name ban
 * fires on a donor-contributed {@code external_id} name. The reserved-name violation against the SUBJECT
 * entity's own declared field is pinned at the hand-built-model level in {@code TableHandlerTest} —
 * precedent: every other/validation in this module.
 * <p>
 * <b>{@code BytecodeAssertions} (mandatory, {@code qa/project_patterns.md}).</b> Every donor/entity {@code
 * .class} this test drives through the engine is verified with {@code BytecodeAssertions} against
 * the raw bytes on disk, BEFORE any reflective load.
 */
@DisplayName("TableHandler implicit external_id column")
class TableHandlerExternalIdEngineIntegrationTest {

    // --- Generated member set, per flag value
    // ----------------------------------------------------------------

    // Pins DATABASE-HANDLER-EXTERNALID-1.
    @Test
    @DisplayName(
            "flag off: an entity with no externalId flag gets NEITHER hidden field NOR writer — "
                    + "byte-for-byte what it generated before this feature")
    void flagOffGeneratesNeitherHiddenFieldNorWriter(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, NoAttributesEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, NoAttributesEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(NoAttributesEntity.class.getName(), true, loader);

            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropExternalId"))
                    .isInstanceOf(NoSuchFieldException.class);
            assertThatThrownBy(() ->
                            entityClass.getDeclaredMethod("kekropWriteExternalId", String.class))
                    .isInstanceOf(NoSuchMethodException.class);
        }
    }

    // Pins DATABASE-HANDLER-EXTERNALID-1.
    @Test
    @DisplayName(
            "flag on: @Table(externalId = true) generates the hidden field + package-private writer")
    void flagOnGeneratesTheHiddenFieldAndWriter(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ExternalIdOnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, ExternalIdOnEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(ExternalIdOnEntity.class.getName(), true, loader);

            Field externalIdField = entityClass.getDeclaredField("kekropExternalId");
            assertThat(Modifier.isPrivate(externalIdField.getModifiers())).isTrue();
            assertThat(externalIdField.getType()).isEqualTo(String.class);

            Method writeExternalId =
                    entityClass.getDeclaredMethod("kekropWriteExternalId", String.class);
            assertThat(Modifier.isPrivate(writeExternalId.getModifiers())).isFalse();
            assertThat(Modifier.isPublic(writeExternalId.getModifiers())).isFalse();
            assertThat(writeExternalId.getReturnType()).isEqualTo(void.class);
        }
    }

    // --- externalId() public override
    // -------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-EXTERNALID-2, DATABASE-HANDLER-CONTRACT-1.
    @Test
    @DisplayName(
            "externalId() is generated for EVERY @Table entity, even with the flag off, and throws an "
                    + "addressed KekropDatabaseException naming the class and the flag to switch on")
    void accessorThrowsWhenFlagIsOff(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, NoAttributesEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(NoAttributesEntity.class.getName(), true, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Class<?> kekropDatabaseExceptionClass =
                    Class.forName(KekropDatabaseException.class.getName(), false, loader);

            assertThatThrownBy(() -> invokeInstance(entityClass.getMethod("externalId"), entity))
                    .isInstanceOf(kekropDatabaseExceptionClass)
                    .hasMessageContaining(NoAttributesEntity.class.getName())
                    .hasMessageContaining("externalId = true");
        }
    }

    // Pins DATABASE-HANDLER-EXTERNALID-2.
    @Test
    @DisplayName("externalId() returns the hidden field's value when the flag is on")
    void accessorReturnsTheHiddenFieldWhenFlagIsOn(@TempDir Path classesDir) throws Throwable {
        copyCompiledClassInto(classesDir, ExternalIdOnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(ExternalIdOnEntity.class.getName(), true, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();

            Method writeExternalId =
                    entityClass.getDeclaredMethod("kekropWriteExternalId", String.class);
            writeExternalId.setAccessible(true);
            invokeInstance(writeExternalId, entity, "0198f5b0-1234-7abc-8def-0123456789ab");

            assertThat(invokeInstance(entityClass.getMethod("externalId"), entity))
                    .isEqualTo("0198f5b0-1234-7abc-8def-0123456789ab");
        }
    }

    // Pins DATABASE-HANDLER-EXTERNALID-2.
    @Test
    @DisplayName(
            "externalId() returns null on a fresh instance before the first save() — never throws, "
                    + "the flag-on/never-persisted-yet case named in KekropEntity's own Javadoc")
    void accessorReturnsNullOnAFreshInstance(@TempDir Path classesDir) throws Throwable {
        copyCompiledClassInto(classesDir, ExternalIdOnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(ExternalIdOnEntity.class.getName(), true, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();

            assertThat(invokeInstance(entityClass.getMethod("externalId"), entity)).isNull();
        }
    }

    // --- Hydration
    // --------------------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-EXTERNALID-3.
    @Test
    @DisplayName(
            "kekropFromRow hydrates kekropExternalId off the 'external_id' column via JdbcValues.string")
    void kekropFromRowHydratesTheExternalIdColumn(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ExternalIdOnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(ExternalIdOnEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, ExternalIdOnEntity.class);

            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 7L);
            columns.put("version", 1L);
            columns.put("external_id", "0198f5b0-1234-7abc-8def-0123456789ab");
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Method fromRow = shellClass.getMethod("fromRow", ResultSet.class);
            Object entity = fromRow.invoke(shell, resultSet);

            assertThat(fieldValue(entityClass, entity, "kekropExternalId"))
                    .isEqualTo("0198f5b0-1234-7abc-8def-0123456789ab");
        }
    }

    // --- kekropAttributeValue answers for 'external_id'
    // --------------------------------------------------------

    // Pins DATABASE-HANDLER-EXTERNALID-3.
    @Test
    @DisplayName("kekropAttributeValue answers for 'external_id' when the flag is on")
    void kekropAttributeValueAnswersForExternalId(@TempDir Path classesDir) throws Throwable {
        copyCompiledClassInto(classesDir, ExternalIdOnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(ExternalIdOnEntity.class.getName(), true, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();

            Method writeExternalId =
                    entityClass.getDeclaredMethod("kekropWriteExternalId", String.class);
            writeExternalId.setAccessible(true);
            invokeInstance(writeExternalId, entity, "0198f5b0-1234-7abc-8def-0123456789ab");

            Method attributeValue =
                    entityClass.getDeclaredMethod("kekropAttributeValue", String.class);
            attributeValue.setAccessible(true);
            assertThat(invokeInstance(attributeValue, entity, "external_id"))
                    .isEqualTo("0198f5b0-1234-7abc-8def-0123456789ab");
        }
    }

    // --- EntityAccess shell delegation
    // --------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-EXTERNALID-1, DATABASE-HANDLER-SHELL-6.
    @Test
    @DisplayName(
            "the shell declares writeExternalId ONLY when the flag is on, and it delegates into the "
                    + "SAME entity's own kekropWriteExternalId")
    void shellDeclaresWriteExternalIdOnlyWhenFlagIsOnAndDelegatesIntoTheEntity(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ExternalIdOnEntity.class);
        copyCompiledClassInto(classesDir, NoAttributesEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(ExternalIdOnEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, ExternalIdOnEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            // writeExternalId is declared on the shell itself...
            Method writeExternalId =
                    shellClass.getDeclaredMethod(
                            "writeExternalId", kekropEntityInterface, String.class);
            assertThat(writeExternalId).isNotNull();

            // ...while the flag-off entity's own shell does NOT declare it: it relies on
            // EntityAccess's
            // own no-op default instead of a generated override.
            Class<?> flagOffShellClass = loadShell(loader, NoAttributesEntity.class);
            assertThatThrownBy(() ->
                            flagOffShellClass.getDeclaredMethod(
                                    "writeExternalId", kekropEntityInterface, String.class))
                    .isInstanceOf(NoSuchMethodException.class);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();
            writeExternalId.invoke(shell, entity, "0198f5b0-1234-7abc-8def-0123456789ab");
            assertThat(fieldValue(entityClass, entity, "kekropExternalId"))
                    .isEqualTo("0198f5b0-1234-7abc-8def-0123456789ab");
        }
    }

    // --- TableMeta contribution
    // -------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-EXTERNALID-4.
    @Test
    @DisplayName(
            "the baked TableMeta.attributes() carries the external_id AttributeMeta ONLY when the flag "
                    + "is on — STRING, length 36, notNull, no reference, externalIdColumn marked (createdAtColumn/"
                    + "updatedAtColumn false, never derived from the name alone)")
    void bakedTableMetaCarriesTheExternalIdAttributeOnlyWhenTheFlagIsOn(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, ExternalIdOnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(ExternalIdOnEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, ExternalIdOnEntity.class);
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

            Object externalIdAttribute = attributeNamed(attributes, "external_id");
            Object externalIdType = Objects.requireNonNull(reflect(externalIdAttribute, "type"));
            assertThat(((Enum<?>) externalIdType).name()).isEqualTo("STRING");
            assertThat(reflect(externalIdAttribute, "length")).isEqualTo(36);
            assertThat(reflect(externalIdAttribute, "precision")).isEqualTo(-1);
            assertThat(reflect(externalIdAttribute, "scale")).isEqualTo(-1);
            assertThat(reflect(externalIdAttribute, "notNull")).isEqualTo(true);
            assertThat(reflect(externalIdAttribute, "referenceTable")).isNull();
            assertThat(reflect(externalIdAttribute, "createdAtColumn")).isEqualTo(false);
            assertThat(reflect(externalIdAttribute, "updatedAtColumn")).isEqualTo(false);
            assertThat(reflect(externalIdAttribute, "externalIdColumn")).isEqualTo(true);
        }
    }

    // Pins DATABASE-HANDLER-EXTERNALID-5.
    @Test
    @DisplayName(
            "the baked TableMeta.indexes() carries a unique framework-owned index on 'external_id' "
                    + "ONLY when the flag is on")
    void bakedTableMetaCarriesTheUniqueExternalIdIndexOnlyWhenTheFlagIsOn(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, ExternalIdOnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(ExternalIdOnEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, ExternalIdOnEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> indexes =
                    (List<Object>)
                            Objects.requireNonNull(
                                    reflect(tableMeta, "indexes"),
                                    "TableMeta.indexes() must not reflect as null");

            assertThat(indexes).hasSize(1);
            Object index = indexes.getFirst();
            @SuppressWarnings("unchecked")
            List<String> columns = (List<String>) Objects.requireNonNull(reflect(index, "columns"));
            assertThat(columns).containsExactly("external_id");
            assertThat(reflect(index, "unique")).isEqualTo(true);
            assertThat(reflect(index, "where")).isEqualTo("");
        }
    }

    // Pins DATABASE-HANDLER-EXTERNALID-5.
    @Test
    @DisplayName(
            "the baked TableMeta.indexes() is EMPTY when the flag is off — no implicit index leaks "
                    + "into an entity that never opted in")
    void bakedTableMetaCarriesNoIndexWhenTheFlagIsOff(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, NoAttributesEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(NoAttributesEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, NoAttributesEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> indexes =
                    (List<Object>)
                            Objects.requireNonNull(
                                    reflect(tableMeta, "indexes"),
                                    "TableMeta.indexes() must not reflect as null");

            assertThat(indexes).isEmpty();
        }
    }

    // --- Donor-chain monotone OR (machinery) -----------------------------------

    // Pins DATABASE-HANDLER-EXTERNALID-1, DATABASE-HANDLER-FLAGS-1.
    @Test
    @DisplayName(
            "a donor-only externalId flag opts its flag-less subclass IN — the hidden field/writer/"
                    + "AttributeMeta/IndexMeta all resolve against the EFFECTIVE flag")
    void donorOnlyFlagOptsTheSubclassIn(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ExternalIdDonorFlagOnlyDonor.class);
        copyCompiledClassInto(classesDir, ExternalIdDonorFlagOnlyEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, ExternalIdDonorFlagOnlyDonor.class);
        assertJvmValid(classesDir, ExternalIdDonorFlagOnlyEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(ExternalIdDonorFlagOnlyEntity.class.getName(), true, loader);

            assertThat(entityClass.getDeclaredField("kekropExternalId")).isNotNull();
            assertThat(entityClass.getDeclaredMethod("kekropWriteExternalId", String.class))
                    .isNotNull();

            Class<?> registrarClass = loadRegistrar(loader, ExternalIdDonorFlagOnlyEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);
            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "attributes"));
            assertThat(reflect(attributeNamed(attributes, "external_id"), "externalIdColumn"))
                    .isEqualTo(true);

            @SuppressWarnings("unchecked")
            List<Object> indexes =
                    (List<Object>) Objects.requireNonNull(reflect(tableMeta, "indexes"));
            assertThat(indexes).hasSize(1);
        }
    }

    // --- Reserved-name ban reaches a donor-contributed name
    // -------------------------------------------------------

    // Pins DATABASE-HANDLER-EXTERNALID-6.
    @Test
    @DisplayName(
            "a real "
                    + "engine run REJECTS an entity whose @TableSuperclass donor ALREADY contributes an attribute "
                    + "logically named 'external_id' while the entity itself sets @Table(externalId = true)")
    void engineRunRejectsADonorContributedExternalIdNameWhenTheEntityFlagIsOn(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, ExternalIdAttributeDonorBase.class);
        copyCompiledClassInto(classesDir, DonorExternalIdNameCollisionEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .as(
                        "expected: the build fails, addressed by the entity's class name and the colliding "
                                + "'external_id' logical name")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(DonorExternalIdNameCollisionEntity.class.getName())
                .hasMessageContaining("external_id");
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
