package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.core.KekropEntities;
import org.kekrop.database.core.metadata.EntityAccess;
import org.kekrop.database.handler.fixture.SnapshotChainDonor;
import org.kekrop.database.handler.fixture.SnapshotChainEntity;
import org.kekrop.database.handler.fixture.SnapshotChainSecondEntity;
import org.kekrop.database.handler.fixture.SnapshotCrossPackageEntity;
import org.kekrop.database.handler.fixture.SnapshotDeepChainBaseDonor;
import org.kekrop.database.handler.fixture.SnapshotDeepChainEntity;
import org.kekrop.database.handler.fixture.SnapshotDeepChainMiddleDonor;
import org.kekrop.database.handler.fixture.SnapshotMutatingDonor;
import org.kekrop.database.handler.fixture.SnapshotMutatingEntity;
import org.kekrop.database.handler.fixture.SnapshotQuadChainEntity;
import org.kekrop.database.handler.fixture.SnapshotQuadChainLowerMiddleDonor;
import org.kekrop.database.handler.fixture.SnapshotQuadChainTopDonor;
import org.kekrop.database.handler.fixture.SnapshotQuadChainUpperMiddleDonor;
import org.kekrop.database.handler.fixture.SnapshotTypedDonor;
import org.kekrop.database.handler.fixture.SnapshotTypedEntity;
import org.kekrop.database.handler.fixture.other.SnapshotCrossPackageDonor;
import org.kekrop.engine.KekropEngine;

/**
 * The end-to-end oracle for — the defect fix for the snapshot copy skipping
 * donor-contributed attributes: {@code TableHandler.buildKekropRefreshSnapshot} iterated only the
 * entity's own declared {@code @Attribute} fields, so a donor's fields never reached the typed snapshot
 * copy, and {@code KekropEntities.changedAttributes} reported every non-default donor-contributed
 * attribute as changed on every update, forever. The fix mirrors the shape {@link
 * TableHandlerAttributeInheritanceEngineIntegrationTest} and {@link
 * TableHandlerHookInheritanceEngineIntegrationTest} already established: a donor carries its own
 * {@code protected kekropCopySnapshotFields(<Donor> target)} member, chained via {@code super} first,
 * and the entity's {@code kekropRefreshSnapshot} calls into it before copying its own fields. Driven
 * through a real {@link KekropEngine} run over compiled {@code .class} fixtures, same reflection-over-a-
 * fresh-classloader style as the two precedent files above.
 * <p>
 * <b>{@code BytecodeAssertions} (mandatory, {@code qa/project_patterns.md}).</b> Every donor/entity this
 * test drives through the engine is verified with {@code BytecodeAssertions} against the raw
 * {@code .class} bytes on disk, BEFORE any reflective load.
 */
@DisplayName("TableHandler/TableSuperclassHandler snapshot-copy defect fix")
class TableHandlerSnapshotInheritanceEngineIntegrationTest {

    // --- Two-level chain: the snapshot copy reaches the donor's field, changedAttributes() is
    // honest ------

    // Pins DATABASE-HANDLER-SNAPSHOT-6, DATABASE-HANDLER-SNAPSHOT-7, DATABASE-HANDLER-SNAPSHOT-8.
    @Test
    @DisplayName(
            "two-level chain: the typed snapshot copy carries the donor's own field value (not a "
                    + "Java default), and changedAttributes(snapshot, entity) reports the EMPTY set when nothing "
                    + "changed and ONLY the donor-contributed attribute when just that one changed")
    void twoLevelChainSnapshotCarriesTheDonorFieldAndChangedAttributesIsHonest(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, SnapshotChainDonor.class);
        copyCompiledClassInto(classesDir, SnapshotChainEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, SnapshotChainDonor.class);
        assertJvmValid(classesDir, SnapshotChainEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(SnapshotChainEntity.class.getName(), true, loader);
            Class<?> donorClass = Class.forName(SnapshotChainDonor.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, SnapshotChainEntity.class);
            Class<?> shellClass = loadShell(loader, SnapshotChainEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(registrarClass);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            setField(donorClass, entity, "donorLabel", "D1");
            setField(entityClass, entity, "entityLabel", "E1");
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            assertThat(fieldValue(donorClass, snapshot, "donorLabel"))
                    .as(
                            "the fix under test: the donor-chain call inside kekropRefreshSnapshot must "
                                    + "copy the donor's own field into the typed snapshot copy, not leave it at "
                                    + "its Java default")
                    .isEqualTo("D1");
            assertThat(fieldValue(entityClass, snapshot, "entityLabel")).isEqualTo("E1");

            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as(
                            "nothing changed yet — otherwise every non-default donor attribute would be "
                                    + "reported as changed on every update, forever")
                    .isEmpty();

            setField(donorClass, entity, "donorLabel", "D2");
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as("only the donor-contributed attribute actually changed")
                    .containsExactly("donor_label");

            setField(entityClass, entity, "entityLabel", "E2");
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as("both the donor-contributed and the entity's own attribute changed")
                    .containsExactlyInAnyOrder("donor_label", "entity_label");
        }
    }

    // Pins DATABASE-HANDLER-SNAPSHOT-8.
    @Test
    @DisplayName(
            "two-level chain: a @BeforeUpdate hook reading the 'old' parameter's DONOR-declared "
                    + "field observes the last-synchronised value, not a default — the hook body itself is the "
                    + "oracle here, not a reflective read of the snapshot")
    void beforeUpdateHookObservesTheDonorContributedAttributesPreviousValue(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, SnapshotChainDonor.class);
        copyCompiledClassInto(classesDir, SnapshotChainEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(SnapshotChainEntity.class.getName(), true, loader);
            Class<?> donorClass = Class.forName(SnapshotChainDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, SnapshotChainEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            setField(donorClass, entity, "donorLabel", "Original");
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            // The entity's NEW state, about to be written — the hook must see "Original", not
            // "Changed".
            setField(donorClass, entity, "donorLabel", "Changed");

            Method beforeUpdate =
                    shellClass.getMethod(
                            "beforeUpdate", kekropEntityInterface, kekropEntityInterface);
            beforeUpdate.invoke(shell, entity, snapshot);

            assertThat(fieldValue(entityClass, entity, "lastOldDonorLabel"))
                    .as(
                            "the fixture's own @BeforeUpdate hook reads old.donorLabel directly in Java source "
                                    + "— old (the snapshot) must have its donor field populated, otherwise "
                                    + "this would read null instead of the last-synchronised 'Original'")
                    .isEqualTo("Original");
        }
    }

    // --- Three-level chain: the copy cascades through TWO donor hops
    // ----------------------------------------

    // Pins DATABASE-HANDLER-SNAPSHOT-6, DATABASE-HANDLER-SNAPSHOT-8.
    @Test
    @DisplayName(
            "three-level chain: the typed snapshot copy carries BOTH donors' own field values "
                    + "(cascaded through two super hops) plus the entity's own, and changedAttributes() reports "
                    + "the empty set when nothing changed and exactly the changed subset otherwise")
    void threeLevelChainSnapshotCascadesThroughTwoDonorHops(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, SnapshotDeepChainBaseDonor.class);
        copyCompiledClassInto(classesDir, SnapshotDeepChainMiddleDonor.class);
        copyCompiledClassInto(classesDir, SnapshotDeepChainEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, SnapshotDeepChainBaseDonor.class);
        assertJvmValid(classesDir, SnapshotDeepChainMiddleDonor.class);
        assertJvmValid(classesDir, SnapshotDeepChainEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(SnapshotDeepChainEntity.class.getName(), true, loader);
            Class<?> baseDonorClass =
                    Class.forName(SnapshotDeepChainBaseDonor.class.getName(), true, loader);
            Class<?> middleDonorClass =
                    Class.forName(SnapshotDeepChainMiddleDonor.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, SnapshotDeepChainEntity.class);
            Class<?> shellClass = loadShell(loader, SnapshotDeepChainEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(registrarClass);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            setField(baseDonorClass, entity, "baseLabel", "B1");
            setField(middleDonorClass, entity, "middleLabel", "M1");
            setField(entityClass, entity, "entityLabel", "E1");
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            assertThat(fieldValue(baseDonorClass, snapshot, "baseLabel"))
                    .as("the TOP donor's own field must survive TWO cascaded super calls")
                    .isEqualTo("B1");
            assertThat(fieldValue(middleDonorClass, snapshot, "middleLabel")).isEqualTo("M1");
            assertThat(fieldValue(entityClass, snapshot, "entityLabel")).isEqualTo("E1");

            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as("nothing changed yet")
                    .isEmpty();

            setField(baseDonorClass, entity, "baseLabel", "B2");
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as(
                            "only the TOP donor's own attribute changed — two hops away from the entity")
                    .containsExactly("base_label");
        }
    }

    // --- Cross-package fixture: the generated donor member must be PROTECTED unconditionally
    // ---------------

    // Pins DATABASE-HANDLER-SNAPSHOT-8.
    @Test
    @DisplayName(
            "cross-package donor/entity: the entity's cross-package super call into the donor's own "
                    + "generated kekropCopySnapshotFields links and runs without an IllegalAccessError, and the "
                    + "snapshot still carries the donor's field — ClassFile.verify alone cannot see a link-time "
                    + "access-level defect, only actually INVOKING the generated code can")
    void crossPackageDonorChainCopiesTheSnapshotWithoutIllegalAccessError(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, SnapshotCrossPackageDonor.class);
        copyCompiledClassInto(classesDir, SnapshotCrossPackageEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, SnapshotCrossPackageDonor.class);
        assertJvmValid(classesDir, SnapshotCrossPackageEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(SnapshotCrossPackageEntity.class.getName(), true, loader);
            Class<?> donorClass =
                    Class.forName(SnapshotCrossPackageDonor.class.getName(), true, loader);
            Class<?> shellClass = loadShell(loader, SnapshotCrossPackageEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            setField(donorClass, entity, "donorLabel", "CrossPackage");
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            // Actually INVOKING the generated code (not merely verifying it structurally) is what
            // would
            // surface an illegally-narrow super-chain target — it only fails at link time, on first
            // use
            // of that call site; ClassFile.verify above already passed either way.
            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            assertThat(fieldValue(donorClass, snapshot, "donorLabel")).isEqualTo("CrossPackage");
        }
    }

    // --- four-level chain, three cascaded super hops -------------------------

    // Pins DATABASE-HANDLER-SNAPSHOT-8.
    @Test
    @DisplayName(
            "four-level chain: the typed snapshot copy carries ALL THREE donor levels' own field "
                    + "values, cascaded through THREE super hops, plus the entity's own")
    void fourLevelChainSnapshotCascadesThroughThreeDonorHops(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, SnapshotQuadChainTopDonor.class);
        copyCompiledClassInto(classesDir, SnapshotQuadChainUpperMiddleDonor.class);
        copyCompiledClassInto(classesDir, SnapshotQuadChainLowerMiddleDonor.class);
        copyCompiledClassInto(classesDir, SnapshotQuadChainEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, SnapshotQuadChainTopDonor.class);
        assertJvmValid(classesDir, SnapshotQuadChainUpperMiddleDonor.class);
        assertJvmValid(classesDir, SnapshotQuadChainLowerMiddleDonor.class);
        assertJvmValid(classesDir, SnapshotQuadChainEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(SnapshotQuadChainEntity.class.getName(), true, loader);
            Class<?> topDonorClass =
                    Class.forName(SnapshotQuadChainTopDonor.class.getName(), true, loader);
            Class<?> upperMiddleDonorClass =
                    Class.forName(SnapshotQuadChainUpperMiddleDonor.class.getName(), true, loader);
            Class<?> lowerMiddleDonorClass =
                    Class.forName(SnapshotQuadChainLowerMiddleDonor.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, SnapshotQuadChainEntity.class);
            Class<?> shellClass = loadShell(loader, SnapshotQuadChainEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(registrarClass);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            setField(topDonorClass, entity, "topLabel", "T1");
            setField(upperMiddleDonorClass, entity, "upperLabel", "U1");
            setField(lowerMiddleDonorClass, entity, "lowerLabel", "L1");
            setField(entityClass, entity, "entityLabel", "E1");
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            assertThat(fieldValue(topDonorClass, snapshot, "topLabel"))
                    .as("the TOPMOST donor's own field must survive THREE cascaded super calls")
                    .isEqualTo("T1");
            assertThat(fieldValue(upperMiddleDonorClass, snapshot, "upperLabel")).isEqualTo("U1");
            assertThat(fieldValue(lowerMiddleDonorClass, snapshot, "lowerLabel")).isEqualTo("L1");
            assertThat(fieldValue(entityClass, snapshot, "entityLabel")).isEqualTo("E1");

            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as("nothing changed yet")
                    .isEmpty();

            setField(topDonorClass, entity, "topLabel", "T2");
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as(
                            "only the TOPMOST donor's own attribute changed — three hops away from the entity")
                    .containsExactly("top_label");
        }
    }

    // --- copy semantics beyond String ----------------------------------------

    // Pins DATABASE-HANDLER-SNAPSHOT-8.
    @Test
    @DisplayName(
            "the snapshot-copy assignment preserves a primitive int, a boxed nullable Long, and a "
                    + "nullable Instant — including a donor attribute that is null both BEFORE and, later, AFTER "
                    + "an intervening non-null value")
    void mixedTypeCopyPreservesEachTypesSemanticsIncludingNullBeforeAndAfter(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, SnapshotTypedDonor.class);
        copyCompiledClassInto(classesDir, SnapshotTypedEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, SnapshotTypedDonor.class);
        assertJvmValid(classesDir, SnapshotTypedEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass = Class.forName(SnapshotTypedEntity.class.getName(), true, loader);
            Class<?> donorClass = Class.forName(SnapshotTypedDonor.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, SnapshotTypedEntity.class);
            Class<?> shellClass = loadShell(loader, SnapshotTypedEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(registrarClass);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            setField(donorClass, entity, "levelBoxed", 7);
            setField(donorClass, entity, "externalRef", 42L);
            // syncedAt (nullable Instant) deliberately left null.
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);

            assertThat(fieldValue(donorClass, snapshot, "levelBoxed"))
                    .as("a notNull boxed Integer field must survive the copy")
                    .isEqualTo(7);
            assertThat(fieldValue(donorClass, snapshot, "externalRef"))
                    .as("a boxed Long field must survive the copy")
                    .isEqualTo(42L);
            assertThat(nullableFieldValue(donorClass, snapshot, "syncedAt"))
                    .as("a nullable donor attribute that is null on `this` must copy as null")
                    .isNull();
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .isEmpty();

            Instant now = Instant.now();
            setField(donorClass, entity, "syncedAt", now);
            assertThat(changedAttributes(loader, kekropEntityInterface, snapshot, entity))
                    .as(
                            "a nullable donor attribute transitioning from null to non-null must be reported")
                    .containsExactly("synced_at");

            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object secondSnapshot =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);
            assertThat(fieldValue(donorClass, secondSnapshot, "syncedAt")).isEqualTo(now);

            setFieldNullable(donorClass, entity, "syncedAt", null);
            assertThat(changedAttributes(loader, kekropEntityInterface, secondSnapshot, entity))
                    .as(
                            "the SAME nullable donor attribute transitioning back from non-null to null must "
                                    + "also be reported — both directions of the null transition, not just one")
                    .containsExactly("synced_at");
        }
    }

    // --- snapshot state is per-instance, never shared/static -----------------

    // Pins DATABASE-HANDLER-SNAPSHOT-8.
    @Test
    @DisplayName(
            "two unrelated @Table entities sharing the SAME donor each maintain an independent "
                    + "snapshot — refreshing one's copy never leaks into the other's")
    void twoUnrelatedEntitiesSharingTheSameDonorMaintainIndependentSnapshots(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, SnapshotChainDonor.class);
        copyCompiledClassInto(classesDir, SnapshotChainEntity.class);
        copyCompiledClassInto(classesDir, SnapshotChainSecondEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> secondEntityClass =
                    Class.forName(SnapshotChainSecondEntity.class.getName(), true, loader);
            Class<?> donorClass = Class.forName(SnapshotChainDonor.class.getName(), true, loader);
            Class<?> firstRegistrarClass = loadRegistrar(loader, SnapshotChainEntity.class);
            Class<?> secondRegistrarClass = loadRegistrar(loader, SnapshotChainSecondEntity.class);
            Class<?> firstShellClass = loadShell(loader, SnapshotChainEntity.class);
            Class<?> secondShellClass = loadShell(loader, SnapshotChainSecondEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(firstRegistrarClass);
            invokeRegistrar(secondRegistrarClass);

            Class<?> firstEntityClass =
                    Class.forName(SnapshotChainEntity.class.getName(), true, loader);
            Object firstEntity = firstEntityClass.getDeclaredConstructor().newInstance();
            setField(donorClass, firstEntity, "donorLabel", "First");
            Object firstShell = firstShellClass.getDeclaredConstructor().newInstance();
            firstShellClass
                    .getMethod("refreshSnapshot", kekropEntityInterface)
                    .invoke(firstShell, firstEntity);

            Object secondEntity = secondEntityClass.getDeclaredConstructor().newInstance();
            setField(donorClass, secondEntity, "donorLabel", "Second");
            Object secondShell = secondShellClass.getDeclaredConstructor().newInstance();
            secondShellClass
                    .getMethod("refreshSnapshot", kekropEntityInterface)
                    .invoke(secondShell, secondEntity);
            Object secondSnapshot =
                    secondShellClass
                            .getMethod("snapshot", kekropEntityInterface)
                            .invoke(secondShell, secondEntity);

            assertThat(fieldValue(donorClass, secondSnapshot, "donorLabel")).isEqualTo("Second");

            // Mutate and re-sync ONLY the first entity — the second entity's own, already-taken
            // snapshot
            // must be completely unaffected.
            setField(donorClass, firstEntity, "donorLabel", "FirstChanged");
            firstShellClass
                    .getMethod("refreshSnapshot", kekropEntityInterface)
                    .invoke(firstShell, firstEntity);
            Object firstSnapshotAfter =
                    firstShellClass
                            .getMethod("snapshot", kekropEntityInterface)
                            .invoke(firstShell, firstEntity);

            assertThat(fieldValue(donorClass, firstSnapshotAfter, "donorLabel"))
                    .isEqualTo("FirstChanged");
            assertThat(fieldValue(donorClass, secondSnapshot, "donorLabel"))
                    .as("two unrelated entities sharing one donor must never share snapshot state")
                    .isEqualTo("Second");
            assertThat(
                            changedAttributes(
                                    loader, kekropEntityInterface, secondSnapshot, secondEntity))
                    .as("the SECOND entity itself was never touched at all")
                    .isEmpty();
        }
    }

    // --- a donor hook mutating its own attribute -----------

    // Pins DATABASE-HANDLER-SNAPSHOT-8.
    @Test
    @DisplayName(
            "a donor's own @BeforeUpdate hook mutating its own inherited attribute never leaks "
                    + "backwards into 'old', and the entity's own hook observes both the mutation and "
                    + "changedAttributes() consistently in the SAME chained call")
    void donorHookMutatingItsOwnAttributeNeverLeaksIntoOldAndStaysConsistentWithChangedAttributes(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, SnapshotMutatingDonor.class);
        copyCompiledClassInto(classesDir, SnapshotMutatingEntity.class);

        EngineTestClassLoaders.runEngine(classesDir);
        assertJvmValid(classesDir, SnapshotMutatingDonor.class);
        assertJvmValid(classesDir, SnapshotMutatingEntity.class);

        try (URLClassLoader loader = freshLoaderFor(classesDir)) {
            Class<?> entityClass =
                    Class.forName(SnapshotMutatingEntity.class.getName(), true, loader);
            Class<?> donorClass =
                    Class.forName(SnapshotMutatingDonor.class.getName(), true, loader);
            Class<?> registrarClass = loadRegistrar(loader, SnapshotMutatingEntity.class);
            Class<?> shellClass = loadShell(loader, SnapshotMutatingEntity.class);
            Class<?> kekropEntityInterface =
                    Class.forName(KekropEntity.class.getName(), false, loader);
            invokeRegistrar(registrarClass);

            Object entity = entityClass.getDeclaredConstructor().newInstance();
            setField(donorClass, entity, "stamp", "Original");
            setField(entityClass, entity, "entityTag", "Tag1");
            Object shell = shellClass.getDeclaredConstructor().newInstance();

            // Establish the first synchronised snapshot (stamp = "Original").
            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshotBefore =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);
            assertThat(fieldValue(donorClass, snapshotBefore, "stamp")).isEqualTo("Original");

            Method beforeUpdate =
                    shellClass.getMethod(
                            "beforeUpdate", kekropEntityInterface, kekropEntityInterface);
            beforeUpdate.invoke(shell, entity, snapshotBefore);

            assertThat(fieldValue(entityClass, entity, "lastOldStamp"))
                    .as(
                            "the entity's own hook's 'old' must be the PRE-hook snapshot, never touched by "
                                    + "the donor hook that already ran earlier in the SAME chained call")
                    .isEqualTo("Original");
            assertThat(fieldValue(entityClass, entity, "stampAtHookTime"))
                    .as(
                            "by the time the entity's own hook runs (base-first order), the donor's own "
                                    + "hook has ALREADY mutated 'this.stamp'")
                    .isEqualTo("donor-touched");
            assertThat(fieldValue(donorClass, entity, "stamp"))
                    .as("the donor hook's mutation is genuinely visible on the live instance")
                    .isEqualTo("donor-touched");

            @SuppressWarnings("unchecked")
            Set<String> reportedChanged =
                    (Set<String>) fieldValue(entityClass, entity, "lastChangedAttributes");
            assertThat(reportedChanged)
                    .as(
                            "changedAttributes(old, this), computed INSIDE the same hook call, must agree "
                                    + "with what actually happened: stamp went from 'Original' to 'donor-touched'")
                    .containsExactly("stamp");

            // The refresh point a successful UPDATE would perform.
            shellClass.getMethod("refreshSnapshot", kekropEntityInterface).invoke(shell, entity);
            Object snapshotAfter =
                    shellClass.getMethod("snapshot", kekropEntityInterface).invoke(shell, entity);
            assertThat(fieldValue(donorClass, snapshotAfter, "stamp"))
                    .as("the post-update snapshot must capture the donor hook's own mutation")
                    .isEqualTo("donor-touched");

            // A second update with nothing else changed: the donor hook re-stamps the SAME literal,
            // so
            // nothing should be reported as changed this time.
            beforeUpdate.invoke(shell, entity, snapshotAfter);
            @SuppressWarnings("unchecked")
            Set<String> secondReportedChanged =
                    (Set<String>) fieldValue(entityClass, entity, "lastChangedAttributes");
            assertThat(secondReportedChanged)
                    .as(
                            "the donor hook re-stamps the identical literal — nothing genuinely changed")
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

    /**
     * Execution fixture: a {@code null}-accepting variant of {@link #setField} — that method's
     * {@code @NotNull value} parameter cannot express writing {@code null} into a nullable reference field
     * (needed to drive the null-BEFORE-and-AFTER transitions the mixed-type test exercises).
     */
    private static void setFieldNullable(
            @NotNull Class<?> owner,
            @NotNull Object instance,
            @NotNull String fieldName,
            @Nullable Object value)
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

    /**
     * Execution fixture: a {@code null}-tolerant variant of {@link #fieldValue} — needed to
     * read back a nullable donor field the mixed-type test deliberately leaves (or drives back to) {@code
     * null}, without tripping {@link #fieldValue}'s own not-null assertion.
     */
    @Nullable
    private static Object nullableFieldValue(
            @NotNull Class<?> owner, @NotNull Object instance, @NotNull String fieldName)
            throws Exception {
        Field field = owner.getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(instance);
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
