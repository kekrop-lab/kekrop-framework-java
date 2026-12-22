package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.KekropEntities;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.handler.fixture.TimestampCreatedOnlySnapshotEntity;
import org.kekrop.database.handler.fixture.TimestampDonorFlagOnlyDonor;
import org.kekrop.database.handler.fixture.TimestampDonorFlagOnlySnapshotEntity;
import org.kekrop.database.handler.fixture.TimestampUpdatedOnlySnapshotEntity;

/**
 * Probes {@code TableHandler.buildKekropRefreshSnapshot}'s fix
 * in its neighbourhood: the flag guarding each hidden timestamp field's copy is the
 * monotone-OR EFFECTIVE flag, not the entity's own {@code @Table} annotation alone, and each of the
 * two fields ({@code kekropCreatedAt}/{@code kekropUpdatedAt}) is guarded independently.
 * <p>
 * Neither the e2e oracle ({@code BuiltInRowTimestampsIT}, which only exercises an entity declaring
 * BOTH flags itself, with no donor) nor own {@code
 * TableHandlerDonorTimestampFlagEngineIntegrationTest} (which never calls {@code kekropRefreshSnapshot}
 * at all — none of its fixtures declare a {@code @BeforeUpdate} hook, and {@code
 * TableHandler#generateHydrationMembers} (private, inaccessible from here) only generates the typed
 * snapshot-copy machinery when one is
 * present anywhere in the visible chain) reaches this method with a donor-derived or single-flag
 * effective flag. This file's three new fixtures (mirroring existing ones plus a trigger hook) close
 * that gap.
 * <p>
 * <b>{@code BytecodeAssertions} (mandatory, {@code qa/project_patterns.md}).</b> Every donor/entity this
 * test drives through the engine is verified with {@code BytecodeAssertions} against the raw
 * {@code .class} bytes on disk, BEFORE any reflective load.
 */
@DisplayName("buildKekropRefreshSnapshot's timestamp-field copy in its neighbourhood")
class TableHandlerRefreshSnapshotTimestampEngineIntegrationTest {

    // Pins DATABASE-HANDLER-SNAPSHOT-5.
    @Test
    @DisplayName(
            "a createdAt flag inherited from a @TableSuperclass donor (never declared on the "
                    + "entity's own @Table) gets the SAME kekropRefreshSnapshot copy behaviour as one declaring "
                    + "the flag itself — the hidden field is not left at its Java default")
    void donorInheritedCreatedAtFlagIsCopiedIntoTheRefreshSnapshot(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TimestampDonorFlagOnlyDonor.class);
        copyCompiledClassInto(classesDir, TimestampDonorFlagOnlySnapshotEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, TimestampDonorFlagOnlyDonor.class);
        assertJvmValid(classesDir, TimestampDonorFlagOnlySnapshotEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(
                            TimestampDonorFlagOnlySnapshotEntity.class.getName(), true, loader);
            Class<?> registrarClass =
                    loadRegistrar(loader, TimestampDonorFlagOnlySnapshotEntity.class);
            Class<?> shellClass = loadShell(loader, TimestampDonorFlagOnlySnapshotEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(registrarClass);

            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropUpdatedAt"))
                    .as(
                            "this fixture's effective updatedAt flag stays off — only createdAt is donor-derived")
                    .isInstanceOf(NoSuchFieldException.class);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Instant stampedAt = Instant.parse("2026-08-19T12:00:00Z");
            setField(entityClass, entity, "kekropCreatedAt", stampedAt);
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            assertThat(fieldValue(entityClass, snapshot, "kekropCreatedAt"))
                    .as(
                            "the fix must reach a donor-derived effective flag exactly like one the "
                                    + "entity declares itself — before that fix this stayed at its Java default "
                                    + "(null) forever, regardless of where the flag came from")
                    .isEqualTo(stampedAt);

            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as(
                            "nothing else on this bare entity changed, and the snapshot now genuinely carries "
                                    + "the same stamp as the live instance — no spurious 'created_at' diff")
                    .isEmpty();
        }
    }

    // Pins DATABASE-HANDLER-SNAPSHOT-5.
    @Test
    @DisplayName(
            "createdAt = true alone (updatedAt off): kekropRefreshSnapshot copies the present field "
                    + "and generates no statement at all for the absent one — the two fields' guards are "
                    + "independent")
    void createdAtOnlyEntityRefreshSnapshotCopiesOnlyThePresentField(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TimestampCreatedOnlySnapshotEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, TimestampCreatedOnlySnapshotEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampCreatedOnlySnapshotEntity.class.getName(), true, loader);
            Class<?> registrarClass =
                    loadRegistrar(loader, TimestampCreatedOnlySnapshotEntity.class);
            Class<?> shellClass = loadShell(loader, TimestampCreatedOnlySnapshotEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(registrarClass);

            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropUpdatedAt"))
                    .isInstanceOf(NoSuchFieldException.class);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Instant stampedAt = Instant.parse("2026-08-19T12:00:00Z");
            setField(entityClass, entity, "kekropCreatedAt", stampedAt);
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            assertThat(fieldValue(entityClass, snapshot, "kekropCreatedAt")).isEqualTo(stampedAt);
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .isEmpty();
        }
    }

    // Pins DATABASE-HANDLER-SNAPSHOT-5.
    @Test
    @DisplayName(
            "updatedAt = true alone (createdAt off): symmetric to the createdAt-only case above")
    void updatedAtOnlyEntityRefreshSnapshotCopiesOnlyThePresentField(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TimestampUpdatedOnlySnapshotEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, TimestampUpdatedOnlySnapshotEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampUpdatedOnlySnapshotEntity.class.getName(), true, loader);
            Class<?> registrarClass =
                    loadRegistrar(loader, TimestampUpdatedOnlySnapshotEntity.class);
            Class<?> shellClass = loadShell(loader, TimestampUpdatedOnlySnapshotEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(registrarClass);

            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropCreatedAt"))
                    .isInstanceOf(NoSuchFieldException.class);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Instant stampedAt = Instant.parse("2026-08-19T12:00:00Z");
            setField(entityClass, entity, "kekropUpdatedAt", stampedAt);
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            assertThat(fieldValue(entityClass, snapshot, "kekropUpdatedAt")).isEqualTo(stampedAt);
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .isEmpty();
        }
    }

    // --- Fixture / reflection / verification helpers
    // -----------------------------------------------------

    @SuppressWarnings("unchecked")
    @NotNull
    private static Set<String> changedAttributes(
            @NotNull URLClassLoader loader,
            @NotNull Class<?> kekropEntityInterface,
            @NotNull Object old,
            @NotNull Object current)
            throws Exception {
        Class<?> kekropEntitiesClass = Class.forName(KekropEntities.class.getName(), true, loader);
        Method changedAttributesMethod =
                kekropEntitiesClass.getMethod(
                        "changedAttributes", kekropEntityInterface, kekropEntityInterface);
        return (Set<String>) changedAttributesMethod.invoke(null, old, current);
    }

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

    private static void setField(
            @NotNull Class<?> owner,
            @NotNull Object instance,
            @NotNull String fieldName,
            @NotNull Object value)
            throws Exception {
        Field field = owner.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(instance, value);
    }

    @NotNull
    private static Object fieldValue(
            @NotNull Class<?> owner, @NotNull Object instance, @NotNull String fieldName)
            throws Exception {
        Field field = owner.getDeclaredField(fieldName);
        field.setAccessible(true);
        Object value = field.get(instance);
        assertThat(value).as("field '" + fieldName + "' on " + owner).isNotNull();
        return value;
    }

    @NotNull
    private static URLClassLoader freshLoaderFor(@NotNull Path classesDir) throws Exception {
        URL[] urls = {
            classesDir.toUri().toURL(),
            codeSourceUrl(KekropEntity.class),
            codeSourceUrl(EntityAccess.class),
            codeSourceUrl(KekropEntities.class),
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
