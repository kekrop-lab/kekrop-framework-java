package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.core.metadata.EntityRegistry;
import org.kekrop.database.handler.fixture.MappingEntity;
import org.kekrop.database.handler.fixture.NoAttributesEntity;
import org.kekrop.engine.KekropEngine;

/**
 * The end-to-end oracle for the implicit version column, driven through a real
 * {@link KekropEngine} run over compiled {@code .class} fixtures (precedent: {@code
 * TableHandlerHookEngineIntegrationTest}). Covers exactly the
 * generated member set (the hidden field plus its two accessors), hydration of the version off a real
 * {@code ResultSet}-shaped fixture (present value, and the pre-upgrade {@code NULL} case), and the
 * {@code TableMeta} contribution. The reserved-name collision check itself is pinned at the hand-built-
 * model level in {@code TableHandlerTest} (no engine run needed to prove a diagnostic's text) — precedent:
 * every other/validation in this module.
 * <p>
 * Reflection-over-a-fresh-classloader style, same rationale as {@code
 * TableHandlerMappingGlueEngineIntegrationTest}'s own Javadoc explains in full; not shared across test
 * classes, per that file's own precedent.
 */
@DisplayName("TableHandler implicit version column")
class TableHandlerVersionEngineIntegrationTest {

    // --- Generated member set
    // --------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-VERSION-1.
    @Test
    @DisplayName(
            "a real engine run generates the hidden kekropVersion field (private Long) plus its two "
                    + "package-private accessors — kekropVersionValue() and kekropWriteVersion(long) — "
                    + "unconditionally, with no annotation involved")
    void generatesTheHiddenVersionFieldAndItsTwoAccessors(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(MappingEntity.class.getName(), true, loader);
            Class<?> longClass = Class.forName(Long.class.getName(), false, loader);

            Field versionField = entityClass.getDeclaredField("kekropVersion");
            assertThat(Modifier.isPrivate(versionField.getModifiers())).isTrue();
            assertThat(versionField.getType()).isEqualTo(longClass);

            Method versionValue = entityClass.getDeclaredMethod("kekropVersionValue");
            assertThat(Modifier.isPrivate(versionValue.getModifiers()))
                    .as("package-private, not private — not PUBLIC or PROTECTED either")
                    .isFalse();
            assertThat(Modifier.isPublic(versionValue.getModifiers())).isFalse();
            assertThat(versionValue.getReturnType()).isEqualTo(longClass);

            Method writeVersion = entityClass.getDeclaredMethod("kekropWriteVersion", long.class);
            assertThat(Modifier.isPrivate(writeVersion.getModifiers())).isFalse();
            assertThat(Modifier.isPublic(writeVersion.getModifiers())).isFalse();
            assertThat(writeVersion.getReturnType()).isEqualTo(void.class);
        }
    }

    // Pins DATABASE-HANDLER-VERSION-1.
    @Test
    @DisplayName(
            "an entity with ZERO @Attribute fields still gets the same version field and accessors — "
                    + "unconditional, like the framework-owned id, never gated on declaring any @Attribute")
    void zeroAttributeEntityStillGetsTheVersionMemberSet(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, NoAttributesEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(NoAttributesEntity.class.getName(), true, loader);

            assertThat(entityClass.getDeclaredField("kekropVersion")).isNotNull();
            assertThat(entityClass.getDeclaredMethod("kekropVersionValue")).isNotNull();
            assertThat(entityClass.getDeclaredMethod("kekropWriteVersion", long.class)).isNotNull();
        }
    }

    // --- Hydration
    // ---------------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-VERSION-4.
    @Test
    @DisplayName(
            "kekropFromRow hydrates kekropVersion off a present 'version' column, exactly like the "
                    + "framework-owned id")
    void kekropFromRowHydratesAPresentVersionValue(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(MappingEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, MappingEntity.class);

            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 5L);
            columns.put("name", "Ada");
            columns.put("age", 30);
            columns.put("score", 100L);
            columns.put("active", true);
            columns.put("balance", java.math.BigDecimal.TEN);
            columns.put("created_at", java.time.Instant.EPOCH);
            columns.put("birth_date", java.time.LocalDate.EPOCH);
            columns.put("version", 7L);
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Method fromRow = shellClass.getMethod("fromRow", ResultSet.class);
            Object entity = fromRow.invoke(shell, resultSet);

            assertThat(fieldValue(entityClass, entity, "kekropVersion")).isEqualTo(7L);
        }
    }

    // Pins DATABASE-HANDLER-VERSION-4.
    @Test
    @DisplayName(
            "kekropFromRow hydrates kekropVersion as null when the 'version' column is absent/NULL — "
                    + "the pre-upgrade-row case the settled 'nullable uniformly' decision exists for, never a "
                    + "fail-fast")
    void kekropFromRowHydratesANullVersionValue(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(MappingEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, MappingEntity.class);

            Map<String, Object> columns = new LinkedHashMap<>();
            columns.put("id", 5L);
            columns.put("name", "Ada");
            columns.put("age", 30);
            columns.put("score", 100L);
            columns.put("active", true);
            columns.put("balance", java.math.BigDecimal.TEN);
            columns.put("created_at", java.time.Instant.EPOCH);
            columns.put("birth_date", java.time.LocalDate.EPOCH);
            // No "version" entry at all — mirrors a row that existed before the upgrade.
            ResultSet resultSet = FakeResultSet.create(columns);

            Object shell = shellClass.getDeclaredConstructor().newInstance();
            Method fromRow = shellClass.getMethod("fromRow", ResultSet.class);
            Object entity = fromRow.invoke(shell, resultSet);

            assertThat(fieldValue(entityClass, entity, "kekropVersion")).isNull();
        }
    }

    // --- The two accessors round-trip
    // -------------------------------------------------------------------

    // Pins DATABASE-HANDLER-VERSION-1.
    @Test
    @DisplayName(
            "kekropWriteVersion(long) then kekropVersionValue() round-trips the value it was given — "
                    + "the pair the core write path uses")
    void writeVersionThenVersionValueRoundTrips(@TempDir Path classesDir) throws Throwable {
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(MappingEntity.class.getName(), true, loader);
            Object entity = entityClass.getDeclaredConstructor().newInstance();

            Method writeVersion = entityClass.getDeclaredMethod("kekropWriteVersion", long.class);
            writeVersion.setAccessible(true);
            invokeInstance(writeVersion, entity, 3L);

            Method versionValue = entityClass.getDeclaredMethod("kekropVersionValue");
            versionValue.setAccessible(true);
            assertThat(invokeInstance(versionValue, entity)).isEqualTo(3L);
        }
    }

    // --- EntityAccess shell delegation --------------------------------------------------------

    // Pins DATABASE-HANDLER-VERSION-1, DATABASE-HANDLER-SHELL-2.
    @Test
    @DisplayName(
            "the generated shell's versionValue(entity)/writeVersion(entity, long) EntityAccess "
                    + "overrides delegate into the SAME entity's own kekropVersionValue()/kekropWriteVersion(long) "
                    + "— not a stub, and generated unconditionally like writeId's own shell override")
    void shellVersionAccessorsDelegateIntoTheEntitysOwnGeneratedMembers(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(MappingEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, MappingEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            // writeVersion(entity, 5) must reach the SAME entity instance's own kekropVersion field
            // —
            // the same "not a stub" proof TableHandlerMappingGlueEngineIntegrationTest already runs
            // for
            // writeId/attributeValue.
            Method writeVersion =
                    shellClass.getMethod("writeVersion", kekropEntityInterface, long.class);
            writeVersion.invoke(shell, entity, 5L);
            assertThat(fieldValue(entityClass, entity, "kekropVersion")).isEqualTo(5L);

            // versionValue(entity) must read back the SAME field just written above.
            Method versionValue = shellClass.getMethod("versionValue", kekropEntityInterface);
            assertThat(versionValue.invoke(shell, entity)).isEqualTo(5L);
        }
    }

    // --- TableMeta contribution
    // ----------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-VERSION-2.
    @Test
    @DisplayName(
            "the baked TableMeta.attributes() carries the implicit version attribute — LONG, "
                    + "nullable, no reference — joining reconciliation like any other column, unlike the "
                    + "framework-owned id which stays out of this list by design")
    void bakedTableMetaCarriesTheVersionAttribute(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, MappingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(MappingEntity.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, MappingEntity.class);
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
            Object versionAttribute = attributeNamed(attributes, "version");

            Object versionAttributeType =
                    Objects.requireNonNull(
                            reflect(versionAttribute, "type"),
                            "AttributeMeta.type() must not reflect as null");
            assertThat(((Enum<?>) versionAttributeType).name()).isEqualTo("LONG");
            assertThat(reflect(versionAttribute, "length")).isEqualTo(-1);
            assertThat(reflect(versionAttribute, "precision")).isEqualTo(-1);
            assertThat(reflect(versionAttribute, "scale")).isEqualTo(-1);
            assertThat(reflect(versionAttribute, "notNull")).isEqualTo(false);
            assertThat(reflect(versionAttribute, "referenceTable")).isNull();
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
