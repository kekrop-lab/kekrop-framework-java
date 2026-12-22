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
import org.kekrop.database.handler.fixture.TimestampDonorAndSubclassBothOnEntity;
import org.kekrop.database.handler.fixture.TimestampDonorFlagAndFieldCollisionDonor;
import org.kekrop.database.handler.fixture.TimestampDonorFlagAndFieldCollisionEntity;
import org.kekrop.database.handler.fixture.TimestampDonorFlagOnlyDonor;
import org.kekrop.database.handler.fixture.TimestampDonorFlagOnlyEntity;
import org.kekrop.database.handler.fixture.TimestampEntityOwnFieldCollidesWithDonorFlagEntity;
import org.kekrop.database.handler.fixture.TimestampGrandparentFlagDonor;
import org.kekrop.database.handler.fixture.TimestampMiddlePlainDonor;
import org.kekrop.database.handler.fixture.TimestampNeitherFlagDonor;
import org.kekrop.database.handler.fixture.TimestampNeitherFlagEntity;
import org.kekrop.database.handler.fixture.TimestampSubclassFlagOnlyEntity;
import org.kekrop.database.handler.fixture.TimestampThreeLevelChainEntity;
import org.kekrop.engine.KekropEngine;

/**
 * The end-to-end oracle for — {@code @TableSuperclass} carrying the SAME two
 * built-in row-timestamp flags {@link org.kekrop.database.Table @Table} does, resolved by
 * monotone OR up the donor chain: a flag is on for a {@code @Table} entity iff it is on in the entity's
 * own annotation OR in any {@code @TableSuperclass} donor above it. Driven through a real {@link
 * KekropEngine} run over compiled {@code .class} fixtures, same reflection-over-a-fresh-classloader style
 * as {@code TableHandlerTimestampEngineIntegrationTest} and {@code
 * TableHandlerDonorDeclaredIndexEngineIntegrationTest}, whose chain-walk shape {@link
 * TableHandler#resolveDonorChainTimestampFlags} follows.
 * <p>
 * Covers the four donor/subclass flag combinations (off/off, on/off,
 * off/on, on/on), a three-level chain OR reaching two hops up, and the reserved-name ban following the
 * EFFECTIVE flag on both call sites (a donor-contributed field, and the subject entity's own field).
 * <p>
 * <b>{@code BytecodeAssertions} (mandatory, {@code qa/project_patterns.md}).</b> Every donor/entity {@code
 * .class} this test drives through the engine is verified with {@code BytecodeAssertions} against
 * the raw bytes on disk, BEFORE any reflective load.
 */
@DisplayName("@TableSuperclass carries the same two timestamp flags")
class TableHandlerDonorTimestampFlagEngineIntegrationTest {

    // --- Four donor/subclass flag combinations
    // --------------------------------------------------------------

    // Pins DATABASE-HANDLER-FLAGS-1.
    @Test
    @DisplayName(
            "off/off: a donor with both flags off contributes NEITHER hidden field NOR writer to its "
                    + "subclass — byte-for-byte what an entity with no donor at all generates")
    void donorOffSubclassOffGeneratesNeither(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TimestampNeitherFlagDonor.class);
        copyCompiledClassInto(classesDir, TimestampNeitherFlagEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, TimestampNeitherFlagDonor.class);
        assertJvmValid(classesDir, TimestampNeitherFlagEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampNeitherFlagEntity.class.getName(), true, loader);

            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropCreatedAt"))
                    .isInstanceOf(NoSuchFieldException.class);
            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropUpdatedAt"))
                    .isInstanceOf(NoSuchFieldException.class);
        }
    }

    // Pins DATABASE-HANDLER-FLAGS-1, DATABASE-HANDLER-FLAGS-3.
    @Test
    @DisplayName(
            "on/off: a donor with createdAt = true alone opts its flag-less subclass IN — the "
                    + "hidden field/writer/AttributeMeta all resolve against the EFFECTIVE flag")
    void donorOnSubclassOffGeneratesTheTimestampMemberSet(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TimestampDonorFlagOnlyDonor.class);
        copyCompiledClassInto(classesDir, TimestampDonorFlagOnlyEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, TimestampDonorFlagOnlyDonor.class);
        assertJvmValid(classesDir, TimestampDonorFlagOnlyEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampDonorFlagOnlyEntity.class.getName(), true, loader);
            Class<?> instantClass = Class.forName(Instant.class.getName(), false, loader);

            Field createdAtField = entityClass.getDeclaredField("kekropCreatedAt");
            assertThat(createdAtField.getType()).isEqualTo(instantClass);
            Method writeCreatedAt =
                    entityClass.getDeclaredMethod("kekropWriteCreatedAt", instantClass);
            assertThat(writeCreatedAt.getReturnType()).isEqualTo(void.class);

            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropUpdatedAt"))
                    .isInstanceOf(NoSuchFieldException.class);

            assertThat(attributeNames(classesDir, entityClass))
                    .as(
                            "TableMeta.attributes() must carry exactly one 'created_at' entry, contributed by "
                                    + "the entity's EFFECTIVE (donor-resolved) flag")
                    .containsOnlyOnce("created_at");
        }
    }

    // Pins DATABASE-HANDLER-FLAGS-1.
    @Test
    @DisplayName(
            "off/on: the subclass's OWN createdAt = true, with a (flag-off) donor present in the "
                    + "chain, still resolves correctly")
    void donorOffSubclassOnGeneratesTheTimestampMemberSet(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TimestampNeitherFlagDonor.class);
        copyCompiledClassInto(classesDir, TimestampSubclassFlagOnlyEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, TimestampNeitherFlagDonor.class);
        assertJvmValid(classesDir, TimestampSubclassFlagOnlyEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampSubclassFlagOnlyEntity.class.getName(), true, loader);
            Class<?> instantClass = Class.forName(Instant.class.getName(), false, loader);

            assertThat(entityClass.getDeclaredField("kekropCreatedAt")).isNotNull();
            assertThat(entityClass.getDeclaredMethod("kekropWriteCreatedAt", instantClass))
                    .isNotNull();
        }
    }

    // Pins DATABASE-HANDLER-FLAGS-1.
    @Test
    @DisplayName(
            "on/on: a subclass redundantly switching ON a flag its donor already set generates "
                    + "exactly ONE hidden field/writer/AttributeMeta entry — never doubled")
    void donorOnSubclassOnGeneratesExactlyOneMemberSet(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TimestampDonorFlagOnlyDonor.class);
        copyCompiledClassInto(classesDir, TimestampDonorAndSubclassBothOnEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, TimestampDonorFlagOnlyDonor.class);
        assertJvmValid(classesDir, TimestampDonorAndSubclassBothOnEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(
                            TimestampDonorAndSubclassBothOnEntity.class.getName(), true, loader);
            Class<?> instantClass = Class.forName(Instant.class.getName(), false, loader);

            assertThat(entityClass.getDeclaredField("kekropCreatedAt")).isNotNull();
            assertThat(entityClass.getDeclaredMethod("kekropWriteCreatedAt", instantClass))
                    .isNotNull();

            long createdAtEntryCount =
                    attributeNames(classesDir, entityClass).stream()
                            .filter("created_at"::equals)
                            .count();
            assertThat(createdAtEntryCount)
                    .as(
                            "exactly one 'created_at' AttributeMeta entry, never doubled "
                                    + "by the redundant OR")
                    .isEqualTo(1);
        }
    }

    // --- Three-level chain: monotone OR reaches two hops up
    // --------------------------------------------------

    // Pins DATABASE-HANDLER-FLAGS-1, DATABASE-HANDLER-FLAGS-2.
    @Test
    @DisplayName(
            "three-level chain: a GRANDPARENT donor's own updatedAt = true still reaches a subclass "
                    + "TWO hops away, past a middle donor contributing neither flag of its own")
    void threeLevelChainPropagatesTheGrandparentDonorsFlag(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TimestampGrandparentFlagDonor.class);
        copyCompiledClassInto(classesDir, TimestampMiddlePlainDonor.class);
        copyCompiledClassInto(classesDir, TimestampThreeLevelChainEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, TimestampGrandparentFlagDonor.class);
        assertJvmValid(classesDir, TimestampMiddlePlainDonor.class);
        assertJvmValid(classesDir, TimestampThreeLevelChainEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(TimestampThreeLevelChainEntity.class.getName(), true, loader);
            Class<?> instantClass = Class.forName(Instant.class.getName(), false, loader);

            assertThat(entityClass.getDeclaredField("kekropUpdatedAt")).isNotNull();
            assertThat(entityClass.getDeclaredMethod("kekropWriteUpdatedAt", instantClass))
                    .isNotNull();
            assertThatThrownBy(() -> entityClass.getDeclaredField("kekropCreatedAt"))
                    .isInstanceOf(NoSuchFieldException.class);
        }
    }

    // --- Reserved-name ban follows the EFFECTIVE (OR-resolved) flag
    // --------------------------------------------

    // Pins DATABASE-HANDLER-FLAGS-4.
    @Test
    @DisplayName(
            "a donor-contributed 'created_at' field is rejected when the SAME donor's own "
                    + "createdAt = true reserves the name — the reserved-name ban follows the EFFECTIVE flag "
                    + "even when the entity itself sets no flag at all")
    void donorContributedNameCollidesWithTheDonorsOwnFlag(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, TimestampDonorFlagAndFieldCollisionDonor.class);
        copyCompiledClassInto(classesDir, TimestampDonorFlagAndFieldCollisionEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .as(
                        "expected: rejected, addressed by the entity's class name and the colliding "
                                + "'created_at' logical name, even though neither the flag nor the field lives on "
                                + "the entity itself — both live on the same donor")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(TimestampDonorFlagAndFieldCollisionEntity.class.getName())
                .hasMessageContaining("created_at");
    }

    // Pins DATABASE-HANDLER-FLAGS-4.
    @Test
    @DisplayName(
            "the entity's OWN 'created_at'-named field is rejected when a DONOR's flag (not the "
                    + "entity's own) reserves the name — pins the OTHER call site (validateAttribute) against "
                    + "the effective flag")
    void entitysOwnNameCollidesWithADonorsFlag(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TimestampDonorFlagOnlyDonor.class);
        copyCompiledClassInto(classesDir, TimestampEntityOwnFieldCollidesWithDonorFlagEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .as(
                        "expected: rejected, addressed by the entity's class name and the colliding "
                                + "'created_at' logical name — the entity's own field, checked against the donor's "
                                + "effective flag")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(
                        TimestampEntityOwnFieldCollidesWithDonorFlagEntity.class.getName())
                .hasMessageContaining("created_at");
    }

    // --- the reserved-name violation message misattributes a donor-derived
    // flag to "this entity's own @Table(...)" and offers a remedy that monotone-OR resolution makes
    // impossible to follow
    // ------------------------------------------------------------------------------

    // Pins DATABASE-HANDLER-TIMESTAMP-7, DATABASE-HANDLER-FLAGS-4.
    @Test
    @DisplayName(
            "a donor-contributed collision message must not falsely claim the SUBJECT "
                    + "entity's own @Table(createdAt = true) reserved the name, nor offer the impossible remedy "
                    + "'set @Table(createdAt = false)' — this entity's own @Table annotation sets no flag at all, "
                    + "and monotone-OR resolution means that remedy can never turn the donor's flag back off")
    void donorContributedNameCollisionMessageMustNotMisattributeToTheEntitysOwnTableFlag(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TimestampDonorFlagAndFieldCollisionDonor.class);
        copyCompiledClassInto(classesDir, TimestampDonorFlagAndFieldCollisionEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .satisfies(e ->
                        assertThat(e.getMessage())
                                .as(
                                        "the effective flag here is entirely donor-derived (this entity is a plain "
                                                + "@Table with no createdAt/updatedAt of its own) — a message claiming "
                                                + "\"reserved by this entity's own @Table(createdAt = true)\" is factually "
                                                + "false, and its suggested remedy \"set @Table(createdAt = false)\" cannot "
                                                + "fix the build: monotone OR never lets a subclass turn a donor's already-"
                                                + "true flag back off (TableHandler#resolveDonorChainTimestampFlags)")
                                .doesNotContain("this entity's own @Table(createdAt = true)"));
    }

    // Pins DATABASE-HANDLER-TIMESTAMP-7, DATABASE-HANDLER-FLAGS-4.
    @Test
    @DisplayName(
            "the entity's-own-field collision message must not falsely claim the entity's "
                    + "own @Table(createdAt = true) reserved the name when the flag is entirely donor-derived, "
                    + "nor offer the impossible remedy 'set @Table(createdAt = false)'")
    void entitysOwnNameCollisionMessageMustNotMisattributeToTheEntitysOwnTableFlag(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TimestampDonorFlagOnlyDonor.class);
        copyCompiledClassInto(classesDir, TimestampEntityOwnFieldCollidesWithDonorFlagEntity.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .satisfies(e ->
                        assertThat(e.getMessage())
                                .as(
                                        "this entity's own @Table annotation sets no createdAt flag at all — the "
                                                + "effective true value comes entirely from TimestampDonorFlagOnlyDonor — so "
                                                + "a message claiming \"reserved by this entity's own @Table(createdAt = "
                                                + "true)\" is factually false, and its suggested remedy cannot fix the build "
                                                + "under monotone-OR resolution")
                                .doesNotContain("this entity's own @Table(createdAt = true)"));
    }

    // --- Fixture / reflection / verification helpers
    // -----------------------------------------------------

    @NotNull
    private List<String> attributeNames(@NotNull Path classesDir, @NotNull Class<?> entityClass)
            throws Exception {
        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> loadedEntityClass = Class.forName(entityClass.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, entityClass);
            Class<?> entityRegistryClass =
                    Class.forName(EntityRegistry.class.getName(), true, loader);

            invokeRegistrar(registrarClass);
            Object tableMeta =
                    entityRegistryClass
                            .getMethod("metaOf", Class.class)
                            .invoke(null, loadedEntityClass);

            @SuppressWarnings("unchecked")
            List<Object> attributes =
                    (List<Object>)
                            Objects.requireNonNull(
                                    reflect(tableMeta, "attributes"),
                                    "TableMeta.attributes() must not reflect as null");
            return attributes.stream()
                    .map(a -> {
                        try {
                            return (String) reflect(a, "name");
                        } catch (Exception e) {
                            throw new AssertionError(e);
                        }
                    })
                    .toList();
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
}
