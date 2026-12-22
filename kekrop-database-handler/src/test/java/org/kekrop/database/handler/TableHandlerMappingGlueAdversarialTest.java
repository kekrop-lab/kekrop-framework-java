package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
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
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.handler.fixture.ChildEntity;
import org.kekrop.database.handler.fixture.MappingEntity;
import org.kekrop.database.handler.fixture.NoAttributesEntity;
import org.kekrop.database.handler.fixture.OwnerEntity;
import org.kekrop.database.handler.fixture.SecondMappingEntity;
import org.kekrop.database.handler.fixture.SelfReferencingEntity;
import org.kekrop.database.handler.fixture.UnicodeFieldEntity;
import org.kekrop.engine.KekropEngine;

/**
 * Adversarial pass over the mapping-glue codegen,
 * companion to {@code TableHandlerMappingGlueEngineIntegrationTest} — every case here is driven through
 * a real {@link KekropEngine} run (the mandatory execution oracle), probing scenarios the main suite
 * left unlinked: the zero-attribute (id-only) corner, all-NULL column hydration, the
 * self-reference and cross-entity-reference registrar content, a second independent engine run in the
 * same JVM (handler-instance state isolation), a direct double-invocation of the real generated {@code
 * registerAll}, and a Unicode Java field name through the snake_case derivation.
 * <p>
 * Shares {@code TableHandlerMappingGlueEngineIntegrationTest}'s reflection-over-a-fresh-classloader
 * style (own private helpers here, matching that file's own precedent of not sharing test infrastructure
 * across test classes).
 */
@DisplayName("TableHandler mapping-glue codegen (adversarial pass)")
class TableHandlerMappingGlueAdversarialTest {

    // --- Zero-@Attribute (id-only) corner
    // --------------------------------------------------------------

    // Pins DATABASE-HANDLER-HYDRATION-2, DATABASE-HANDLER-HYDRATION-5.
    @Test
    @DisplayName(
            "an entity with ZERO @Attribute fields still generates a working kekropFromRow that "
                    + "hydrates ONLY the framework-owned id (and the implicit version), "
                    + "kekropAttributeValue rejects every name, and its baked TableMeta carries an attribute "
                    + "list holding only the implicit version attribute")
    void zeroAttributeEntityGeneratesIdOnlyHydration(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, NoAttributesEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(NoAttributesEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, NoAttributesEntity.class);

            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 42L);
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Method fromRow = shellClass.getMethod("fromRow", ResultSet.class);
            Object entity = fromRow.invoke(shell, resultSet);

            assertThat(entity).isInstanceOf(entityClass);
            assertThat(fieldValue(entityClass, entity, "kekropId")).isEqualTo(42L);

            Method attributeValue =
                    entityClass.getDeclaredMethod("kekropAttributeValue", String.class);
            attributeValue.setAccessible(true);
            // NOT isInstanceOf(KekropDatabaseException.class): the thrown instance is loaded
            // through the
            // fresh, isolated loader (class Javadoc), so it is a DIFFERENT Class object than this
            // test's
            // own org.kekrop.database.KekropDatabaseException even though the name is identical —
            // isInstanceOf would spuriously fail across that classloader boundary. Compared by name
            // and
            // message instead (precedent: the companion oracle's own invokeStatic-based assertions
            // never
            // isInstanceOf-check a freshLoader-thrown exception either).
            Throwable thrown =
                    catchThrowable(() -> invokeInstance(attributeValue, entity, "anything"));
            assertThat(thrown)
                    .as(
                            "kekropAttributeValue on an id-only entity must still fail fast, never return a "
                                    + "bogus value or NPE")
                    .isNotNull()
                    .extracting(t -> t.getClass().getName())
                    .isEqualTo(KekropDatabaseException.class.getName());
            assertThat(thrown.getMessage()).contains("Unknown attribute");

            Class<?> registrarClass = loadRegistrar(loader, NoAttributesEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);
            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> attributes = (List<Object>) reflect(tableMeta, "attributes");
            assertThat(attributes)
                    .as(
                            "an id-only entity still bakes the implicit version attribute — there is no "
                                    + "@Attribute-free empty list any more, since version joins every entity "
                                    + "unconditionally")
                    .hasSize(1);
            Object versionAttribute = attributeNamed(attributes, "version");
            assertThat(((Enum<?>) Objects.requireNonNull(reflect(versionAttribute, "type"))).name())
                    .isEqualTo("LONG");
            assertThat(reflect(versionAttribute, "notNull")).isEqualTo(false);
            assertThat(reflect(versionAttribute, "referenceTable")).isNull();
        }
    }

    // --- All-NULL column values through kekropFromRow
    // ---------------------------------------------------

    // Pins DATABASE-HANDLER-HYDRATION-2.
    @Test
    @DisplayName(
            "kekropFromRow hydrates every @Attribute field as null when every column is present but "
                    + "NULL, while the framework-owned id (never NULL in a real result set) is still hydrated")
    void kekropFromRowMaterializesAllNullAttributeValues(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(MappingEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, MappingEntity.class);

            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 5L);
            columns.put("name", null);
            columns.put("age", null);
            columns.put("score", null);
            columns.put("active", null);
            columns.put("balance", null);
            columns.put("created_at", null);
            columns.put("birth_date", null);
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Method fromRow = shellClass.getMethod("fromRow", ResultSet.class);
            Object entity = fromRow.invoke(shell, resultSet);

            assertThat(fieldValue(entityClass, entity, "kekropId")).isEqualTo(5L);
            assertThat(fieldValue(entityClass, entity, "name")).isNull();
            assertThat(fieldValue(entityClass, entity, "age")).isNull();
            assertThat(fieldValue(entityClass, entity, "score")).isNull();
            assertThat(fieldValue(entityClass, entity, "active")).isNull();
            assertThat(fieldValue(entityClass, entity, "balance")).isNull();
            assertThat(fieldValue(entityClass, entity, "createdAt")).isNull();
            assertThat(fieldValue(entityClass, entity, "birthDate")).isNull();
        }
    }

    // --- Self-reference and cross-entity reference chain — registrar CONTENT, not just "doesn't
    // throw" --

    // Pins DATABASE-HANDLER-META-4.
    @Test
    @DisplayName(
            "a self-referencing entity's baked AttributeMeta.referenceTable resolves to its OWN "
                    + "logical table name (Context.neighbor() on the class currently being handled)")
    void selfReferencingEntityBakesReferenceTableAsItsOwnTableName(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, SelfReferencingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(SelfReferencingEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, SelfReferencingEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            assertThat(reflect(tableMeta, "name")).isEqualTo("self_referencing_entity");

            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    Objects.requireNonNull(
                            (List<Object>) reflect(tableMeta, "attributes"), "attributes");
            Object parentIdAttribute = attributeNamed(attributes, "parent_id");
            assertThat(reflect(parentIdAttribute, "referenceTable"))
                    .as(
                            "a self-reference must resolve to the entity's OWN logical table name, never null "
                                    + "and never the Java qualified class name")
                    .isEqualTo("self_referencing_entity");
        }
    }

    // Pins DATABASE-HANDLER-META-4, DATABASE-HANDLER-REGISTRAR-1.
    @Test
    @DisplayName(
            "a cross-entity reference chain (ChildEntity -> OwnerEntity) bakes referenceTable as the "
                    + "TARGET's own logical table name, and BOTH entities' own registrars register cleanly "
                    + "(one registrar per entity, not one shared registrar)")
    void crossEntityReferenceChainBakesTargetsTableName(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, OwnerEntity.class);
        copyCompiledClassInto(classesDir, ChildEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> ownerClass = Class.forName(OwnerEntity.class.getName(), true, loader);
            Class<?> childClass = Class.forName(ChildEntity.class.getName(), true, loader);
            Class<?> ownerRegistrarClass = loadRegistrar(loader, OwnerEntity.class);
            Class<?> childRegistrarClass = loadRegistrar(loader, ChildEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(ownerRegistrarClass);
            invokeRegistrar(childRegistrarClass);

            assertThatCode(() ->
                            entityRegistryClass
                                    .getMethod("metaOf", Class.class)
                                    .invoke(null, ownerClass))
                    .as(
                            "the OwnerEntity target itself must also be registered, by its OWN registrar")
                    .doesNotThrowAnyException();

            Object childTableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, childClass);
            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    Objects.requireNonNull(
                            (List<Object>) reflect(childTableMeta, "attributes"), "attributes");
            Object ownerIdAttribute = attributeNamed(attributes, "owner_id");
            assertThat(reflect(ownerIdAttribute, "referenceTable")).isEqualTo("owner_entity");
        }
    }

    // --- A second, independent engine run in the same JVM — no shared registrar state to leak
    // ----------

    // Pins DATABASE-HANDLER-REGISTRAR-4.
    @Test
    @DisplayName(
            "a second, independent KekropEngine run in the same JVM gets a FRESH TableHandler "
                    + "instance (ServiceLoader.load() re-instantiates providers per run): its generated registrar "
                    + "resolves cleanly and references ONLY the entity THAT run processed — structurally "
                    + "guaranteed now: a per-entity registrar carries no accumulated "
                    + "instance state across entities or runs to leak in the first place, unlike a "
                    + "single, module-accumulated registrar")
    void secondEngineRunInSameJvmDoesNotLeakRegistrarStateAcrossRuns(
            @TempDir Path firstDir, @TempDir Path secondDir) throws Exception {
        copyCompiledClassInto(firstDir, MappingEntity.class);
        copyCompiledClassInto(secondDir, SecondMappingEntity.class);

        EngineTestClassLoaders.runEngine(firstDir);
        EngineTestClassLoaders.runEngine(secondDir);

        try (URLClassLoader secondLoader = freshLoaderFor(secondDir)) {
            Class<?> secondEntityClass =
                    Class.forName(SecondMappingEntity.class.getName(), true, secondLoader);
            Class<?> registrarClass = loadRegistrar(secondLoader, SecondMappingEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, secondLoader);

            // The second run's registrar is SecondMappingEntityKekropRegistrar — a class of its
            // own,
            // never MappingEntity's own (first-run) registrar, which does not even exist on
            // secondLoader's search path (it was only ever copied into firstDir). There is no
            // shared
            // accumulation state left to leak between the two runs' TableHandler instances.
            assertThatCode(() -> invokeRegistrar(registrarClass))
                    .as(
                            "the second run's own registrar must resolve cleanly, referencing only the entity "
                                    + "the SECOND run itself processed")
                    .doesNotThrowAnyException();

            assertThatCode(() ->
                            entityRegistryClass
                                    .getMethod("metaOf", Class.class)
                                    .invoke(null, secondEntityClass))
                    .doesNotThrowAnyException();
        }
    }

    // --- Direct double-invocation of the REAL generated registerAll()
    // ----------------------------------

    // Pins DATABASE-HANDLER-REGISTRAR-7.
    @Test
    @DisplayName(
            "invoking the REAL generated registerAll() a second time fails fast with the "
                    + "duplicate-registration guard — never a silent overwrite, never a different exception shape")
    void invokingTheGeneratedRegisterAllTwiceFailsFastOnDuplicateRegistration(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> registrarClass = loadRegistrar(loader, MappingEntity.class);
            Object registrar = registrarClass.getDeclaredConstructor().newInstance();
            Method registerAll = registrarClass.getMethod("registerAll");

            registerAll.invoke(registrar);

            // Not isInstanceOf(KekropDatabaseException.class) — same fresh-loader
            // classloader-identity
            // gotcha as zeroAttributeEntityGeneratesIdOnlyHydration above; compared by name/message
            // instead.
            // Invoked a SECOND time on the SAME registrar instance — EntityRegistry's own
            // duplicate-registration guard is static/process-wide, so a second call fails fast
            // regardless of registrar instance identity.
            Throwable thrown = catchThrowable(() -> invokeInstance(registerAll, registrar));
            assertThat(thrown)
                    .isNotNull()
                    .extracting(t -> t.getClass().getName())
                    .isEqualTo(KekropDatabaseException.class.getName());
            assertThat(thrown.getMessage())
                    .contains("already registered")
                    .contains(MappingEntity.class.getName());
        }
    }

    // --- Unicode Java field name through the snake_case derivation -------------------------------

    // Pins DATABASE-HANDLER-HYDRATION-2.
    @Test
    @DisplayName(
            "a Unicode-letter Java field name (a legal Java identifier per JLS 3.8) round-trips "
                    + "through the snake_case derivation and every downstream generated member without "
                    + "corruption")
    void unicodeFieldNameRoundTripsThroughGeneratedMembers(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, UnicodeFieldEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(UnicodeFieldEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, UnicodeFieldEntity.class);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass.getMethod("metaOf", Class.class).invoke(null, entityClass);

            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    Objects.requireNonNull(
                            (List<Object>) reflect(tableMeta, "attributes"), "attributes");
            // 2, not 1: the one declared @Attribute plus the implicit version attribute every
            // entity now carries unconditionally.
            assertThat(attributes).hasSize(2);
            Object unicodeAttribute = attributeNamed(attributes, "naïve_user_name");
            assertThat(reflect(unicodeAttribute, "name"))
                    .as(
                            "the snake_case derivation must preserve the Unicode letter verbatim, only "
                                    + "folding ASCII/Unicode case and inserting word-boundary underscores")
                    .isEqualTo("naïve_user_name");

            Class<?> shellClass = loadShell(loader, UnicodeFieldEntity.class);
            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 1L);
            columns.put("naïve_user_name", "Ada");
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Method fromRow = shellClass.getMethod("fromRow", ResultSet.class);
            Object entity = fromRow.invoke(shell, resultSet);

            assertThat(fieldValue(entityClass, entity, "naïveUserName")).isEqualTo("Ada");
        }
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

    private static Object fieldValue(
            @NotNull Class<?> owner, @NotNull Object instance, @NotNull String fieldName)
            throws Exception {
        Field field = owner.getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(instance);
    }

    /**
     * Invokes an instance method reflectively and unwraps {@link InvocationTargetException} so {@code
     * assertThatThrownBy}/{@code assertThatCode} report the actual thrown cause, not the reflection
     * wrapper (precedent: {@code TableHandlerMappingGlueEngineIntegrationTest#invokeStatic}).
     */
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
