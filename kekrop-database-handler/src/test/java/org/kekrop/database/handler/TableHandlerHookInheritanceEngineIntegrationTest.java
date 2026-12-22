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
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.handler.fixture.AttributeStampingHookDonor;
import org.kekrop.database.handler.fixture.AttributeStampingHookEntity;
import org.kekrop.database.handler.fixture.CrossPackageHookEntity;
import org.kekrop.database.handler.fixture.DonorDuplicateHookDonor;
import org.kekrop.database.handler.fixture.GapBottomHookBaseDonor;
import org.kekrop.database.handler.fixture.GapBottomHookEntity;
import org.kekrop.database.handler.fixture.GapBottomHookMiddleDonor;
import org.kekrop.database.handler.fixture.GapMiddleHookBaseDonor;
import org.kekrop.database.handler.fixture.GapMiddleHookEntity;
import org.kekrop.database.handler.fixture.GapMiddleHookMiddleDonor;
import org.kekrop.database.handler.fixture.HookChainBaseDonor;
import org.kekrop.database.handler.fixture.HookChainEntity;
import org.kekrop.database.handler.fixture.HookChainMiddleDonor;
import org.kekrop.database.handler.fixture.OverriddenHookDonor;
import org.kekrop.database.handler.fixture.OverriddenHookEntity;
import org.kekrop.database.handler.fixture.PackagePrivateHookCrossPackageEntity;
import org.kekrop.database.handler.fixture.ProtectedCrossPackageHookEntity;
import org.kekrop.database.handler.fixture.PublicHookDonor;
import org.kekrop.database.handler.fixture.PublicHookEntity;
import org.kekrop.database.handler.fixture.SameNameBeforeUpdateDonor;
import org.kekrop.database.handler.fixture.SameNameBeforeUpdateEntity;
import org.kekrop.database.handler.fixture.other.CrossPackageHookDonor;
import org.kekrop.database.handler.fixture.other.PackagePrivateHookDonor;
import org.kekrop.database.handler.fixture.other.PackagePrivateHookSamePackageEntity;
import org.kekrop.database.handler.fixture.other.ProtectedCrossPackageHookDonor;
import org.kekrop.engine.KekropEngine;

/**
 * The end-to-end oracle for — hook inheritance via {@code @TableSuperclass}: a
 * donor's own hooks are woven into its own {@code kekrop}-prefixed member exactly like an entity's, the
 * entity's generated hook member calls {@code super} FIRST and its own hook LAST (base-first firing), "at
 * most one hook of each kind" narrows to "per class" (a donor and the entity may each contribute one), and
 * a subclass overriding a donor's hook METHOD fires it exactly once (verified against emitted bytecode,
 * not assumed). Driven through a real {@link KekropEngine} run over compiled {@code .class} fixtures,
 * mirroring {@code TableHandlerAttributeInheritanceEngineIntegrationTest}'s own precedent and helper
 * shapes.
 * <p>
 * <b>{@code BytecodeAssertions} (mandatory, {@code qa/project_patterns.md}).</b> Every donor/entity this
 * test drives through the engine is verified with {@code BytecodeAssertions} against the raw {@code
 * .class} bytes on disk, BEFORE any reflective load.
 */
@DisplayName("TableHandler/TableSuperclassHandler hook inheritance")
class TableHandlerHookInheritanceEngineIntegrationTest {

    // --- Three-level chain: base-first firing order, all three hook kinds
    // --------------------------------

    // Pins DATABASE-HANDLER-HOOKCHAIN-2.
    @Test
    @DisplayName(
            "three-level chain: beforeInsert(entity) fires base donor's hook, THEN the middle donor's, "
                    + "THEN the entity's own — base-first order")
    void threeLevelChainFiresBeforeInsertBaseFirst(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, HookChainBaseDonor.class);
        copyCompiledClassInto(classesDir, HookChainMiddleDonor.class);
        copyCompiledClassInto(classesDir, HookChainEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, HookChainBaseDonor.class);
        assertJvmValid(classesDir, HookChainMiddleDonor.class);
        assertJvmValid(classesDir, HookChainEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(HookChainEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, HookChainEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("beforeInsert", kekropEntityInterface).invoke(shell, entity);

            assertThat(firedHooks(entityClass, entity))
                    .containsExactly("base-insert", "middle-insert", "entity-insert");
        }
    }

    // Pins DATABASE-HANDLER-HOOKCHAIN-2.
    @Test
    @DisplayName("three-level chain: beforeDelete(entity) fires base-first too")
    void threeLevelChainFiresBeforeDeleteBaseFirst(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, HookChainBaseDonor.class);
        copyCompiledClassInto(classesDir, HookChainMiddleDonor.class);
        copyCompiledClassInto(classesDir, HookChainEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(HookChainEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, HookChainEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("beforeDelete", kekropEntityInterface).invoke(shell, entity);

            assertThat(firedHooks(entityClass, entity))
                    .containsExactly("base-delete", "middle-delete", "entity-delete");
        }
    }

    // Pins DATABASE-HANDLER-HOOKCHAIN-2.
    @Test
    @DisplayName(
            "three-level chain: beforeUpdate(entity, null) fires base-first too — every level's own "
                    + "hook runs, in base-first order, regardless of the forwarded snapshot")
    void threeLevelChainFiresBeforeUpdateBaseFirst(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, HookChainBaseDonor.class);
        copyCompiledClassInto(classesDir, HookChainMiddleDonor.class);
        copyCompiledClassInto(classesDir, HookChainEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(HookChainEntity.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, HookChainEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            Method beforeUpdate =
                    shellClass.getMethod(
                            "beforeUpdate", kekropEntityInterface, kekropEntityInterface);
            beforeUpdate.invoke(shell, entity, null);

            assertThat(firedHooks(entityClass, entity))
                    .containsExactly("base-update", "middle-update", "entity-update");
        }
    }

    // --- Scope item 4: an overridden hook fires exactly once
    // -----------------------------------------------

    // Pins DATABASE-HANDLER-HOOKCHAIN-5.
    @Test
    @DisplayName(
            "an entity overriding a donor's hook METHOD (same name and zero-argument descriptor) fires "
                    + "the OVERRIDE exactly once — never the base donor's own body, never twice")
    void overriddenHookFiresExactlyOnce(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, OverriddenHookDonor.class);
        copyCompiledClassInto(classesDir, OverriddenHookEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, OverriddenHookDonor.class);
        assertJvmValid(classesDir, OverriddenHookEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(OverriddenHookEntity.class.getName(), true, loader);
            Class<?> donorClass = Class.forName(OverriddenHookDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, OverriddenHookEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("beforeInsert", kekropEntityInterface).invoke(shell, entity);

            @SuppressWarnings("unchecked")
            List<String> overrideLog = (List<String>) fieldValue(donorClass, entity, "overrideLog");
            assertThat(overrideLog)
                    .as(
                            "the override must fire exactly once — a double-fire would show 'entity' twice, "
                                    + "and a missing suppression would let the donor's own base body run too")
                    .containsExactly("entity");
        }
    }

    // --- a donor and its subclass in DIFFERENT packages --------

    // Pins DATABASE-HANDLER-HOOKCHAIN-6.
    @Test
    @DisplayName(
            "cross-package donor/entity: the donor's own private hook and the entity's own "
                    + "same-named private hook are NOT a JLS override of one another and both fire — base "
                    + "(donor) first, entity last — and the entity's cross-package super chain call into the "
                    + "donor's glue links and runs without an IllegalAccessError")
    void crossPackageDonorAndEntityBothFireTheirOwnSameNamedPrivateHook(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, CrossPackageHookDonor.class);
        copyCompiledClassInto(classesDir, CrossPackageHookEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, CrossPackageHookDonor.class);
        assertJvmValid(classesDir, CrossPackageHookEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(CrossPackageHookEntity.class.getName(), true, loader);
            Class<?> donorClass =
                    Class.forName(CrossPackageHookDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, CrossPackageHookEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            // Actually INVOKING the generated code (not merely verifying it structurally) is what
            // makes
            // this fixture catch the donor-glue access defect: an illegally-narrow super-chain
            // target only fails at link
            // time, on first use of that call site — ClassFile.verify above already passed either
            // way.
            shellClass.getMethod("beforeInsert", kekropEntityInterface).invoke(shell, entity);

            @SuppressWarnings("unchecked")
            List<String> firedHooks = (List<String>) fieldValue(donorClass, entity, "firedHooks");
            assertThat(firedHooks)
                    .as(
                            "the donor's own private onFire() and the entity's own same-named "
                                    + "private onFire() are independent methods, not an override — both must "
                                    + "fire, base (donor) first")
                    .containsExactly("donor", "entity");
        }
    }

    // --- the PACKAGE_PRIVATE branch of isGenuineHookOverride -

    // Pins DATABASE-HANDLER-HOOKCHAIN-6.
    @Test
    @DisplayName(
            "package-private hook, DIFFERENT package: not a JLS override (a package-private member "
                    + "is not inherited outside its own package), so both the donor's and the entity's own "
                    + "same-named hook fire — base (donor) first")
    void packagePrivateHookCrossPackageBothFire(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, PackagePrivateHookDonor.class);
        copyCompiledClassInto(classesDir, PackagePrivateHookCrossPackageEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, PackagePrivateHookDonor.class);
        assertJvmValid(classesDir, PackagePrivateHookCrossPackageEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(
                            PackagePrivateHookCrossPackageEntity.class.getName(), true, loader);
            Class<?> donorClass =
                    Class.forName(PackagePrivateHookDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, PackagePrivateHookCrossPackageEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("beforeInsert", kekropEntityInterface).invoke(shell, entity);

            @SuppressWarnings("unchecked")
            List<String> firedHooks = (List<String>) fieldValue(donorClass, entity, "firedHooks");
            assertThat(firedHooks)
                    .as(
                            "cross-package package-private hooks are two independent methods, not an "
                                    + "override — both must fire, base (donor) first")
                    .containsExactly("donor", "entity");
        }
    }

    // Pins DATABASE-HANDLER-HOOKCHAIN-5.
    @Test
    @DisplayName(
            "package-private hook, SAME package: a genuine JLS override, so the entity's override "
                    + "fires exactly once — never the donor's own body, never twice")
    void packagePrivateHookSamePackageFiresExactlyOnce(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, PackagePrivateHookDonor.class);
        copyCompiledClassInto(classesDir, PackagePrivateHookSamePackageEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, PackagePrivateHookDonor.class);
        assertJvmValid(classesDir, PackagePrivateHookSamePackageEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(
                            PackagePrivateHookSamePackageEntity.class.getName(), true, loader);
            Class<?> donorClass =
                    Class.forName(PackagePrivateHookDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, PackagePrivateHookSamePackageEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("beforeInsert", kekropEntityInterface).invoke(shell, entity);

            @SuppressWarnings("unchecked")
            List<String> firedHooks = (List<String>) fieldValue(donorClass, entity, "firedHooks");
            assertThat(firedHooks)
                    .as(
                            "same-package package-private hooks ARE a genuine override — the override must "
                                    + "fire exactly once, a double-fire would show 'entity' twice")
                    .containsExactly("entity");
        }
    }

    // --- Scope item 3: "at most one hook of each kind" narrows to "per class"
    // ------------------------------

    // Pins DATABASE-HANDLER-HOOKCHAIN-1.
    @Test
    @DisplayName(
            "a real engine run fails the build, addressed by the donor's class name and both method "
                    + "names, when a @TableSuperclass donor declares more than one @BeforeInsert method in the "
                    + "SAME class — the rule narrows to \"per class\", it does not relax the same-class case")
    void engineRunRejectsTwoBeforeInsertHooksOnTheSameDonor(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, DonorDuplicateHookDonor.class);

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(DonorDuplicateHookDonor.class.getName())
                .hasMessageContaining("more than one @BeforeInsert method")
                .hasMessageContaining("'onInsertA'")
                .hasMessageContaining("'onInsertB'");
    }

    // --- ordering under depth — a chain level that declares NO hook --------

    // Pins DATABASE-HANDLER-HOOKCHAIN-3, DATABASE-HANDLER-HOOKCHAIN-4.
    @Test
    @DisplayName(
            "gap in the MIDDLE of a three-level chain: the middle donor declares no hook at all, but "
                    + "still relays the base donor's own hook through to the entity — base-first, nothing lost")
    void gapInTheMiddleOfTheChainDoesNotBreakOrSwallowTheChain(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, GapMiddleHookBaseDonor.class);
        copyCompiledClassInto(classesDir, GapMiddleHookMiddleDonor.class);
        copyCompiledClassInto(classesDir, GapMiddleHookEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, GapMiddleHookBaseDonor.class);
        assertJvmValid(classesDir, GapMiddleHookMiddleDonor.class);
        assertJvmValid(classesDir, GapMiddleHookEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(GapMiddleHookEntity.class.getName(), true, loader);
            Class<?> baseDonorClass =
                    Class.forName(GapMiddleHookBaseDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, GapMiddleHookEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("beforeInsert", kekropEntityInterface).invoke(shell, entity);

            @SuppressWarnings("unchecked")
            List<String> firedHooks =
                    (List<String>) fieldValue(baseDonorClass, entity, "firedHooks");
            assertThat(firedHooks)
                    .as(
                            "the middle donor contributes nothing of its own, but its relay-only generated "
                                    + "kekropBeforeInsert() must still forward the base donor's own call through "
                                    + "to the entity")
                    .containsExactly("base-insert", "entity-insert");
        }
    }

    // Pins DATABASE-HANDLER-HOOKCHAIN-3.
    @Test
    @DisplayName(
            "gap at the BOTTOM of a three-level chain: the leaf entity declares no hook at all, but "
                    + "both donor levels above it still fire through the entity's own shell")
    void gapAtTheBottomOfTheChainStillFiresEveryInheritedHook(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, GapBottomHookBaseDonor.class);
        copyCompiledClassInto(classesDir, GapBottomHookMiddleDonor.class);
        copyCompiledClassInto(classesDir, GapBottomHookEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, GapBottomHookBaseDonor.class);
        assertJvmValid(classesDir, GapBottomHookMiddleDonor.class);
        assertJvmValid(classesDir, GapBottomHookEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(GapBottomHookEntity.class.getName(), true, loader);
            Class<?> baseDonorClass =
                    Class.forName(GapBottomHookBaseDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, GapBottomHookEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("beforeInsert", kekropEntityInterface).invoke(shell, entity);

            @SuppressWarnings("unchecked")
            List<String> firedHooks =
                    (List<String>) fieldValue(baseDonorClass, entity, "firedHooks");
            assertThat(firedHooks)
                    .as(
                            "the entity itself declares no hook of its own, but its shell must still be wired "
                                    + "to a relay-only kekropBeforeInsert() that fires everything the visible "
                                    + "donor chain contributes")
                    .containsExactly("base-insert", "middle-insert");
        }
    }

    // --- the full override matrix, protected/public branches ----------------

    // Pins DATABASE-HANDLER-HOOKCHAIN-5.
    @Test
    @DisplayName(
            "protected donor hook, DIFFERENT package: a genuine JLS override (protected IS inherited "
                    + "across packages, unlike package-private) — the override fires exactly once, and the "
                    + "cross-package super chain call links and runs without an IllegalAccessError")
    void protectedHookCrossPackageOverrideFiresExactlyOnce(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, ProtectedCrossPackageHookDonor.class);
        copyCompiledClassInto(classesDir, ProtectedCrossPackageHookEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, ProtectedCrossPackageHookDonor.class);
        assertJvmValid(classesDir, ProtectedCrossPackageHookEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(ProtectedCrossPackageHookEntity.class.getName(), true, loader);
            Class<?> donorClass =
                    Class.forName(ProtectedCrossPackageHookDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, ProtectedCrossPackageHookEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            // Actually INVOKING (not merely ClassFile.verify-verifying) is what would surface a
            // cross-package link-time IllegalAccessError, exactly like the private-hook
            // cross-package
            // fixture pair above.
            shellClass.getMethod("beforeInsert", kekropEntityInterface).invoke(shell, entity);

            @SuppressWarnings("unchecked")
            List<String> stampLog = (List<String>) fieldValue(donorClass, entity, "stampLog");
            assertThat(stampLog)
                    .as(
                            "a cross-package protected override must fire exactly once — never the donor's "
                                    + "own body, never twice")
                    .containsExactly("entity");
        }
    }

    // Pins DATABASE-HANDLER-HOOKCHAIN-5.
    @Test
    @DisplayName("public donor hook, same package: a genuine JLS override — fires exactly once")
    void publicHookOverrideFiresExactlyOnce(@TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, PublicHookDonor.class);
        copyCompiledClassInto(classesDir, PublicHookEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, PublicHookDonor.class);
        assertJvmValid(classesDir, PublicHookEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(PublicHookEntity.class.getName(), true, loader);
            Class<?> donorClass = Class.forName(PublicHookDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, PublicHookEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("beforeInsert", kekropEntityInterface).invoke(shell, entity);

            @SuppressWarnings("unchecked")
            List<String> stampLog = (List<String>) fieldValue(donorClass, entity, "stampLog");
            assertThat(stampLog)
                    .as(
                            "a public override must fire exactly once — never the donor's own body, never twice")
                    .containsExactly("entity");
        }
    }

    // --- @BeforeUpdate — the no-suppression argument, verified in practice -

    // Pins DATABASE-HANDLER-HOOKCHAIN-7.
    @Test
    @DisplayName(
            "donor and entity both declare @BeforeUpdate under the SAME method name (different "
                    + "descriptors — each parameter is typed to its own declaring class): a name collision alone "
                    + "must never suppress either side, both fire, base first")
    void sameNamedBeforeUpdateHooksAreNeverSuppressedByNameAlone(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, SameNameBeforeUpdateDonor.class);
        copyCompiledClassInto(classesDir, SameNameBeforeUpdateEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, SameNameBeforeUpdateDonor.class);
        assertJvmValid(classesDir, SameNameBeforeUpdateEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(SameNameBeforeUpdateEntity.class.getName(), true, loader);
            Class<?> donorClass =
                    Class.forName(SameNameBeforeUpdateDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, SameNameBeforeUpdateEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            Method beforeUpdate =
                    shellClass.getMethod(
                            "beforeUpdate", kekropEntityInterface, kekropEntityInterface);
            beforeUpdate.invoke(shell, entity, null);

            @SuppressWarnings("unchecked")
            List<String> updateLog = (List<String>) fieldValue(donorClass, entity, "updateLog");
            assertThat(updateLog)
                    .as(
                            "BOTH the donor's own onUpdate(Donor) and the entity's own onUpdate(Entity) must "
                                    + "fire — they are overloads, not an override, despite sharing a method name")
                    .containsExactly("donor", "entity");
        }
    }

    // --- hooks plus attributes together -------------------------------------

    // Pins DATABASE-HANDLER-HOOKCHAIN-9.
    @Test
    @DisplayName(
            "a donor's own @BeforeInsert hook stamps a donor-declared PRIVATE attribute, and the "
                    + "stamped value is reachable through the generated kekropAttributeValue read chain — the "
                    + "same door the write path walks through to reach the persisted row")
    void donorHookStampsItsOwnAttributeAndTheValueReachesTheAttributeReadChain(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, AttributeStampingHookDonor.class);
        copyCompiledClassInto(classesDir, AttributeStampingHookEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, AttributeStampingHookDonor.class);
        assertJvmValid(classesDir, AttributeStampingHookEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> donorClass =
                    Class.forName(AttributeStampingHookDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, AttributeStampingHookEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity =
                    Class.forName(AttributeStampingHookEntity.class.getName(), true, loader)
                            .getDeclaredConstructor()
                            .newInstance();
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            Field stampedByField = donorClass.getDeclaredField("stampedBy");
            stampedByField.setAccessible(true);
            assertThat(stampedByField.get(entity)).as("unstamped before the hook runs").isNull();

            shellClass.getMethod("beforeInsert", kekropEntityInterface).invoke(shell, entity);

            assertThat(fieldValue(donorClass, entity, "stampedBy"))
                    .as("the donor's own hook mutated its own private field directly")
                    .isEqualTo("donor-hook");

            Method attributeValue =
                    shellClass.getMethod("attributeValue", kekropEntityInterface, String.class);
            assertThat(attributeValue.invoke(shell, entity, "stamped_by"))
                    .as(
                            "the stamped value is reachable through the same generated read chain the write "
                                    + "path (a real save()) uses to build the persisted row")
                    .isEqualTo("donor-hook");
        }
    }

    // --- Fixture / reflection / verification helpers
    // -----------------------------------------------------

    @SuppressWarnings("unchecked")
    @NotNull
    private static List<String> firedHooks(
            @NotNull Class<?> loaderScopedEntityClass, @NotNull Object entity) throws Exception {
        // The field is declared on HookChainBaseDonor (the TOP of the chain), not on the entity
        // itself —
        // getDeclaredField only ever looks at the exact class it is called on, never a superclass,
        // so the
        // lookup must go through the loader-scoped base donor class, not the entity's own.
        Class<?> baseDonorClass = loaderScopedEntityClass.getSuperclass().getSuperclass();
        assertThat(baseDonorClass.getName()).isEqualTo(HookChainBaseDonor.class.getName());
        return (List<String>) fieldValue(baseDonorClass, entity, "firedHooks");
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
    private static Class<?> loadShell(@NotNull URLClassLoader loader, @NotNull Class<?> entityType)
            throws Exception {
        return Class.forName(
                entityType.getPackageName() + "." + entityType.getSimpleName() + "KekropAccess",
                true,
                loader);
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
