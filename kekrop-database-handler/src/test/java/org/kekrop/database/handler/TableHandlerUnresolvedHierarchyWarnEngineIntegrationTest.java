package org.kekrop.database.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.handler.fixture.CorruptibleBaseEntity;
import org.kekrop.database.handler.fixture.DiamondShortCircuitEntity;
import org.kekrop.database.handler.fixture.EntityWithBothUnresolvedSuperclassAndInterface;
import org.kekrop.database.handler.fixture.EntityWithCorruptibleSuperclass;
import org.kekrop.database.handler.fixture.FlatNonImplementingEntity;
import org.kekrop.database.handler.fixture.ProvingContract;
import org.kekrop.database.handler.fixture.TransitiveBaseEntity;
import org.kekrop.database.handler.fixture.TransitiveEntity;
import org.kekrop.database.handler.fixture.UnresolvedAncestorMarker;
import org.kekrop.database.handler.fixture.UnresolvedInterfaceEntity;
import org.kekrop.database.handler.fixture.UnresolvedSuperclassEntity;
import org.kekrop.database.handler.fixture.UnresolvedSuperclassEntityWithPrimitiveAttribute;
import org.kekrop.engine.EngineLog;
import org.kekrop.engine.KekropEngine;

/**
 * The engine-integration oracle: when the {@code KekropEntity} hierarchy walk
 * of a {@code @Table} entity ends {@code UNRESOLVED} (an ancestor sits outside this build's compiled-
 * output folder, or its {@code .class} file is present but unreadable), the build must emit ONE build-time
 * WARN line per entity through the engine's own log — naming the entity, the first unresolvable ancestor,
 * the cause where available, and that the check was skipped for that entity — while {@code
 * UNRESOLVED} still never fails the build. Driven through a real {@link KekropEngine} run over compiled
 * {@code .class} fixtures (precedent: {@code TableHandlerEngineIntegrationTest}), with a
 * <b>capturing</b> {@link EngineLog} injected via the existing {@link KekropEngine#KekropEngine(EngineLog)}
 * constructor (precedent: {@code KekropEngineNeighborLoadSummaryTest}'s {@code CapturingLog} idiom).
 * <p>
 * <b>Verify-stage additions (adversarial pass).</b> Tests 7–9 probe edges beyond the
 * original shape: determinism of the "first unresolved ancestor" capture across
 * simultaneously-unresolved arms, coexistence with an unrelated DB2.x violation, and that {@code
 * EntityReach.IMPLEMENTS} short-circuits past the {@code UNRESOLVED} check with no warn leaking from an
 * abandoned sibling arm. Test 3's cause assertions are additionally strengthened to pin the {@code
 * Throwable#toString} (type + message) contract specifically, not merely a message substring.
 * <p>
 * <b>Ancestor isolation.</b> Every scenario that wants an ancestor genuinely UNRESOLVED
 * simulates that by simply not copying its {@code .class} into the run's (temp) {@code classesDir} — that
 * alone was a faithful simulation only as long as {@code ClassWorld.loadNeighbor} had no fallback source.
 * Since {@code KekropEngine.run} also consults the run's compile classpath
 * ({@code EngineInput.classLoader}) for a neighbor absent from {@code classesDir}; here that loader is
 * this test class's own JVM classloader, which trivially still carries every ancestor fixture (they are
 * ordinary compiled test classes on this module's own test classpath) — the opposite of "genuinely absent
 * from the compile classpath" a real out-of-project ancestor would be. Every scenario below that needs an
 * ancestor UNRESOLVED therefore passes {@link #hidingAncestors} instead of the bare
 * {@code getClass.getClassLoader}, so the fallback finds nothing there either — restoring, not
 * changing, each test's original "absent from classesDir AND from the compile classpath" premise. A
 * scenario whose ancestor IS meant to resolve (copied into {@code classesDir}) needs no hiding: a
 * {@code classesDir} hit always wins over the fallback regardless of what the classpath loader carries.
 */
@DisplayName("build-time WARN when the KekropEntity hierarchy walk ends UNRESOLVED")
class TableHandlerUnresolvedHierarchyWarnEngineIntegrationTest {

    // --- 1. Out-of-build superclass ancestor
    // -------------------------------------------------------------

    // Pins DATABASE-HANDLER-HIERARCHY-9.
    @Test
    @DisplayName(
            "an entity with an out-of-build superclass ancestor gets exactly one addressed WARN, "
                    + "and the build still succeeds")
    void engineWarnsOnceForAnEntityWithAnOutOfBuildSuperclassAncestor(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, UnresolvedSuperclassEntity.class);
        // TransitiveBaseEntity.class is deliberately NOT copied: it is UnresolvedSuperclassEntity's
        // superclass and, absent from the staged classes folder AND hidden from the classpath
        // loader
        // below, makes the walk UNRESOLVED.
        CapturingLog log = new CapturingLog();

        assertThatCode(() ->
                        EngineTestClassLoaders.runEngine(
                                log, classesDir, hidingAncestors(TransitiveBaseEntity.class)))
                .as("UNRESOLVED must never fail the build (tri-state posture)")
                .doesNotThrowAnyException();

        assertThat(log.warns)
                .as("exactly one warn line for the one UNRESOLVED entity in this run")
                .hasSize(1);
        assertThat(log.warns.getFirst())
                .as(
                        "the warn line is addressed: entity + the first unresolvable ancestor, stating the "
                                + "check was skipped")
                .contains(UnresolvedSuperclassEntity.class.getName())
                .contains(TransitiveBaseEntity.class.getName())
                .containsIgnoringCase("skip")
                .startsWith(
                        "KekropEntity check skipped for "
                                + UnresolvedSuperclassEntity.class.getName()
                                + ": ")
                .contains(
                        "its hierarchy walk could not resolve ancestor '"
                                + TransitiveBaseEntity.class.getName()
                                + "'");
    }

    // --- 2. Out-of-build superinterface ancestor
    // ---------------------------------------------------------

    // Pins DATABASE-HANDLER-HIERARCHY-9.
    @Test
    @DisplayName(
            "an entity with an out-of-build superinterface ancestor gets exactly one addressed WARN, "
                    + "and the build still succeeds")
    void engineWarnsOnceForAnEntityWithAnOutOfBuildSuperinterfaceAncestor(@TempDir Path classesDir)
            throws Exception {
        copyCompiledClassInto(classesDir, UnresolvedInterfaceEntity.class);
        // UnresolvedAncestorMarker.class is deliberately NOT copied: it is
        // UnresolvedInterfaceEntity's
        // superinterface and, absent from the staged classes folder AND hidden from the classpath
        // loader
        // below, makes the walk UNRESOLVED.
        CapturingLog log = new CapturingLog();

        assertThatCode(() ->
                        EngineTestClassLoaders.runEngine(
                                log, classesDir, hidingAncestors(UnresolvedAncestorMarker.class)))
                .as("UNRESOLVED must never fail the build (tri-state posture)")
                .doesNotThrowAnyException();

        assertThat(log.warns)
                .as("exactly one warn line for the one UNRESOLVED entity in this run")
                .hasSize(1);
        assertThat(log.warns.getFirst())
                .as(
                        "the warn line is addressed: entity + the first unresolvable ancestor, stating the "
                                + "check was skipped")
                .contains(UnresolvedInterfaceEntity.class.getName())
                .contains(UnresolvedAncestorMarker.class.getName())
                .containsIgnoringCase("skip")
                .startsWith(
                        "KekropEntity check skipped for "
                                + UnresolvedInterfaceEntity.class.getName()
                                + ": ")
                .contains(
                        "its hierarchy walk could not resolve ancestor '"
                                + UnresolvedAncestorMarker.class.getName()
                                + "'");
    }

    // --- 3. Ancestor .class present but unreadable/corrupt: the WARN carries a cause
    // ---------------------

    // Pins DATABASE-HANDLER-HIERARCHY-13.
    @Test
    @DisplayName(
            "when the unresolvable ancestor's .class file is present but corrupt, the WARN carries the "
                    + "genuine bytecode-read-failure cause — distinguishing it from the plain 'ancestor absent' "
                    + "WARN for the same entity, whose cause is only a missing-file path")
    void engineWarnCarriesACauseWhenTheAncestorClassFileIsPresentButCorrupt(
            @TempDir Path absentAncestorClassesDir,
            @TempDir Path corruptAncestorClassesDir,
            @TempDir Path corruptAncestorClasspathDir)
            throws Exception {
        // Baseline: the plain "ancestor .class file absent" scenario, same entity+ancestor pair as
        // below —
        // EntityWithCorruptibleSuperclass / CorruptibleBaseEntity, NOT UnresolvedSuperclassEntity /
        // TransitiveBaseEntity (that pair stays reserved for tests 1 and 6, its shape untouched).
        copyCompiledClassInto(absentAncestorClassesDir, EntityWithCorruptibleSuperclass.class);
        // CorruptibleBaseEntity.class is deliberately NOT copied here, and hidden from the
        // classpath loader
        // below, so this baseline stays genuinely UNRESOLVED rather than resolving via fallback.
        CapturingLog absentAncestorLog = new CapturingLog();
        EngineTestClassLoaders.runEngine(
                absentAncestorLog,
                absentAncestorClassesDir,
                hidingAncestors(CorruptibleBaseEntity.class));

        // Same entity, but this time CorruptibleBaseEntity.class IS present — just corrupt
        // (unreadable) rather
        // than absent, and on the COMPILE CLASSPATH rather than in the scanned classes folder: a
        // corrupt
        // method body inside the folder fails the whole run at the annotation scan
        // (FRAMEWORK-MATCHING-5,
        // DATABASE-HANDLER-HIERARCHY-13), so only a classpath ancestor, read in full by the
        // neighbor
        // fallback, reaches the WARN with a cause. The folder therefore holds only the entity; the
        // corrupt ancestor is served by an extra classpath entry in front of the (hidden) real one.
        copyCompiledClassInto(corruptAncestorClassesDir, EntityWithCorruptibleSuperclass.class);
        writeCorruptClassFileAt(corruptAncestorClasspathDir, CorruptibleBaseEntity.class);
        CapturingLog corruptAncestorLog = new CapturingLog();
        URL[] corruptAncestorClasspath = {corruptAncestorClasspathDir.toUri().toURL()};

        assertThatCode(
                        () -> {
                            // Both loaders are closed here (runEngine also closes the child it is
                            // handed).
                            try (URLClassLoader hiding =
                                            hidingAncestors(CorruptibleBaseEntity.class);
                                    URLClassLoader corruptAncestorLoader =
                                            new URLClassLoader(corruptAncestorClasspath, hiding)) {
                                EngineTestClassLoaders.runEngine(
                                        corruptAncestorLog,
                                        corruptAncestorClassesDir,
                                        corruptAncestorLoader);
                            }
                        })
                .as(
                        "an unreadable ancestor .class file must never fail the build either ("
                                + "neighborOrNull posture)")
                .doesNotThrowAnyException();

        assertThat(corruptAncestorLog.warns)
                .as("exactly one warn line for the one UNRESOLVED entity in this run")
                .hasSize(1);
        String corruptAncestorWarnLine = corruptAncestorLog.warns.getFirst();
        assertThat(corruptAncestorWarnLine)
                .contains(EntityWithCorruptibleSuperclass.class.getName())
                .contains(CorruptibleBaseEntity.class.getName());
        assertThat(absentAncestorLog.warns).hasSize(1);
        String absentAncestorWarnLine = absentAncestorLog.warns.getFirst();

        // Honesty check: BOTH scenarios route through the SAME neighborOrNull
        // swallow path (TableHandler's Javadoc), so BOTH warn lines carry SOME cause text — an
        // absent
        // .class ALSO fails with a non-null cause (ClassWorld#loadNeighbor's IOException). What
        // must
        // distinguish the two lines is WHICH cause: the corrupt case's cause is the genuine
        // bytecode-read
        // failure BytecodeMapper.read reports ("Cannot read class bytes: ..."), never present on
        // the
        // absent-ancestor line, whose cause is only the underlying NoSuchFileException's bare file
        // path.
        assertThat(corruptAncestorWarnLine)
                .as(
                        "a present-but-corrupt ancestor's cause is the genuine bytecode-read failure, not a "
                                + "missing-file path")
                .containsIgnoringCase("cannot read class bytes");
        assertThat(absentAncestorWarnLine)
                .as(
                        "a plain absent .class file never produces the bytecode-read-failure cause text — its "
                                + "cause is only the missing-file path")
                .doesNotContainIgnoringCase("cannot read class bytes");

        // Warn-text-stability pin (verify-stage): the captured cause is specifically
        // Throwable.toString() — the exception TYPE plus its message (TableHandler.neighborOrNull's
        // Javadoc) — not the bare Throwable.getMessage(). A substring-only check of the failure
        // text
        // (above) would pass identically under EITHER form, since BytecodeException's own MESSAGE
        // already
        // reads "Cannot read class bytes: ...". Asserting the exception's simple class name is
        // present is
        // what actually distinguishes toString() from getMessage().
        assertThat(corruptAncestorWarnLine)
                .as(
                        "the corrupt case's cause carries its exception TYPE (BytecodeException), proving the "
                                + "cause text is genuinely Throwable.toString(), not just its message")
                .contains("BytecodeException");
        assertThat(absentAncestorWarnLine)
                .as(
                        "the absent case's cause ALSO carries its exception TYPE (NoSuchFileException) — the "
                                + "toString() form applies uniformly to both failure paths, not only the corrupt one")
                .contains("NoSuchFileException");

        assertThat(corruptAncestorWarnLine)
                .as(
                        "the two warn lines for the SAME entity+ancestor pair must differ, and now for the "
                                + "RIGHT reason (a genuinely different cause), not by accident")
                .isNotEqualTo(absentAncestorWarnLine);
    }

    // --- 4. Negative: a fully IMPLEMENTS (in-build) hierarchy gets no such warn
    // ---------------------------

    // Pins DATABASE-HANDLER-HIERARCHY-10.
    @Test
    @DisplayName(
            "an entity that fully implements KekropEntity via an in-build hierarchy gets no warn")
    void engineEmitsNoUnresolvedHierarchyWarnForAnEntityThatFullyImplementsKekropEntityInBuild(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, TransitiveBaseEntity.class);
        copyCompiledClassInto(classesDir, TransitiveEntity.class);
        CapturingLog log = new CapturingLog();

        assertThatCode(() -> EngineTestClassLoaders.runEngine(log, classesDir))
                .doesNotThrowAnyException();

        assertThat(log.warns)
                .as(
                        "the whole hierarchy resolved within this build (IMPLEMENTS) — nothing to warn about")
                .isEmpty();
    }

    // --- 5. Negative: a flat DOES_NOT_IMPLEMENT hard violation gets no such warn
    // --------------------------

    // Pins DATABASE-HANDLER-HIERARCHY-10.
    @Test
    @DisplayName(
            "a flat entity that does not implement KekropEntity fails with the existing "
                    + "violation and emits no warn")
    void engineEmitsNoUnresolvedHierarchyWarnForAFlatEntityThatDoesNotImplementKekropEntity(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, FlatNonImplementingEntity.class);
        CapturingLog log = new CapturingLog();

        assertThatThrownBy(() -> EngineTestClassLoaders.runEngine(log, classesDir))
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(FlatNonImplementingEntity.class.getName())
                .hasMessageContaining("does not implement");

        assertThat(log.warns)
                .as(
                        "a flat hierarchy resolves DOES_NOT_IMPLEMENT, never UNRESOLVED — nothing to warn about")
                .isEmpty();
    }

    // --- 6. Two independently UNRESOLVED entities in one run: one line each, not
    // deduplicated/repeated ---

    // Pins DATABASE-HANDLER-HIERARCHY-12.
    @Test
    @DisplayName(
            "two independently UNRESOLVED entities in the same run each get their own single warn line")
    void engineWarnsOncePerEntityForTwoIndependentUnresolvedEntitiesInOneRun(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, UnresolvedSuperclassEntity.class);
        copyCompiledClassInto(classesDir, UnresolvedInterfaceEntity.class);
        // Neither TransitiveBaseEntity.class nor UnresolvedAncestorMarker.class is copied, and both
        // are
        // hidden from the classpath loader below: both entities' walks end UNRESOLVED.
        CapturingLog log = new CapturingLog();

        assertThatCode(() ->
                        EngineTestClassLoaders.runEngine(
                                log,
                                classesDir,
                                hidingAncestors(
                                        TransitiveBaseEntity.class,
                                        UnresolvedAncestorMarker.class)))
                .doesNotThrowAnyException();

        assertThat(log.warns)
                .as("one warn line per UNRESOLVED entity — neither deduplicated away nor repeated")
                .hasSize(2);
        assertThat(log.warns)
                .as(
                        "the superclass-side entity's own warn line is present, addressed to its own ancestor")
                .anySatisfy(line ->
                        assertThat(line)
                                .contains(UnresolvedSuperclassEntity.class.getName())
                                .contains(TransitiveBaseEntity.class.getName()));
        assertThat(log.warns)
                .as(
                        "the interface-side entity's own warn line is present, addressed to its own ancestor")
                .anySatisfy(line ->
                        assertThat(line)
                                .contains(UnresolvedInterfaceEntity.class.getName())
                                .contains(UnresolvedAncestorMarker.class.getName()));
    }

    // --- 7. Determinism: BOTH a superclass and a superinterface are unresolved — the FIRST hit
    // wins, stably

    // Pins DATABASE-HANDLER-HIERARCHY-11.
    @Test
    @DisplayName(
            "an entity with BOTH an out-of-build superclass AND an out-of-build superinterface gets "
                    + "exactly one warn, deterministically naming the interface (walked before the superclass) — "
                    + "stable across independent runs")
    void engineWarnDeterministicallyNamesTheInterfaceAncestorOverAnAlsoUnresolvedSuperclass(
            @TempDir Path firstRunClassesDir, @TempDir Path secondRunClassesDir) throws Exception {
        copyCompiledClassInto(
                firstRunClassesDir, EntityWithBothUnresolvedSuperclassAndInterface.class);
        // Neither TransitiveBaseEntity.class (superclass) nor UnresolvedAncestorMarker.class
        // (interface)
        // is copied, and both are hidden from the classpath loader below: BOTH ancestors are
        // simultaneously unresolved.
        CapturingLog firstRunLog = new CapturingLog();
        EngineTestClassLoaders.runEngine(
                firstRunLog,
                firstRunClassesDir,
                hidingAncestors(TransitiveBaseEntity.class, UnresolvedAncestorMarker.class));

        // A second, entirely independent run of the SAME fixture, to prove the capture is
        // deterministic
        // rather than incidentally stable within a single JVM pass.
        copyCompiledClassInto(
                secondRunClassesDir, EntityWithBothUnresolvedSuperclassAndInterface.class);
        CapturingLog secondRunLog = new CapturingLog();
        EngineTestClassLoaders.runEngine(
                secondRunLog,
                secondRunClassesDir,
                hidingAncestors(TransitiveBaseEntity.class, UnresolvedAncestorMarker.class));

        assertThat(firstRunLog.warns)
                .as(
                        "exactly one warn even though TWO ancestors are unresolved — the one-slot capture, not "
                                + "one warn per failed ancestor")
                .hasSize(1);
        String firstRunWarnLine = firstRunLog.warns.getFirst();
        assertThat(firstRunWarnLine)
                .contains(EntityWithBothUnresolvedSuperclassAndInterface.class.getName())
                .as(
                        "the FIRST unresolved ancestor the DFS hits is the superinterface — TableHandler."
                                + "reachOfKekropEntity walks interfaces before the superclass at every node")
                .contains(UnresolvedAncestorMarker.class.getName())
                .as("the never-reached-first superclass must not itself be named in the warn line")
                .doesNotContain(TransitiveBaseEntity.class.getName());

        // NOT a full-line equality against firstRunWarnLine: each run's cause text embeds its OWN
        // @TempDir
        // classesDir's absolute path (via NoSuchFileException's toString()), so the two lines
        // legitimately
        // differ byte-for-byte even though the SAME ancestor is picked both times — a full-string
        // compare
        // here would conflate "determinism of the choice" with "identical incidental path text" and
        // was
        // caught failing exactly that way in this test's own first draft. What "deterministic"
        // actually
        // means is pinned below: the SAME ancestor (the interface, never the superclass) wins every
        // time.
        assertThat(secondRunLog.warns).hasSize(1);
        assertThat(secondRunLog.warns.getFirst())
                .as(
                        "the SAME ancestor (the interface) is captured on an independent, later run — "
                                + "deterministic by construction (a fixed DFS order), not incidental")
                .contains(EntityWithBothUnresolvedSuperclassAndInterface.class.getName())
                .contains(UnresolvedAncestorMarker.class.getName())
                .doesNotContain(TransitiveBaseEntity.class.getName());
    }

    // --- 8. An UNRESOLVED entity that ALSO carries an unrelated DB2.x violation
    // --------------------------

    // Pins DATABASE-HANDLER-HIERARCHY-10.
    @Test
    @DisplayName(
            "an UNRESOLVED entity that ALSO carries an unrelated DB2.x violation still fails on that "
                    + "violation, while the check is silently skipped with its own warn — the two checks are "
                    + "independent")
    void engineWarnsAndStillFailsOnAnUnrelatedViolationWhenTheHierarchyIsAlsoUnresolved(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, UnresolvedSuperclassEntityWithPrimitiveAttribute.class);
        // TransitiveBaseEntity.class is deliberately NOT copied, and hidden from the classpath
        // loader below
        // the walk ends UNRESOLVED, exactly as for UnresolvedSuperclassEntity — but this
        // entity ALSO carries an independent violation (a primitive-typed @Attribute field).
        CapturingLog log = new CapturingLog();

        assertThatThrownBy(() ->
                        EngineTestClassLoaders.runEngine(
                                log, classesDir, hidingAncestors(TransitiveBaseEntity.class)))
                .as(
                        "the UNRESOLVED walk contributes no violation of its own, but the unrelated "
                                + "primitive-attribute violation must still fail the build")
                .isInstanceOf(KekropDatabaseException.class)
                .hasMessageContaining(
                        UnresolvedSuperclassEntityWithPrimitiveAttribute.class.getName())
                .hasMessageContaining("1 violation(s)")
                .hasMessageContaining("field 'count'")
                .hasMessageContaining("primitive Java type 'int'")
                .as(
                        "the check is SKIPPED for an UNRESOLVED walk — it must never turn into a "
                                + "violation of its own alongside the unrelated one")
                .hasMessageNotContaining("must implement");

        assertThat(log.warns)
                .as(
                        "the warn still fires for the skipped check, independent of the build "
                                + "failing on the unrelated violation")
                .hasSize(1);
        assertThat(log.warns.getFirst())
                .contains(UnresolvedSuperclassEntityWithPrimitiveAttribute.class.getName())
                .contains(TransitiveBaseEntity.class.getName());
    }

    // --- 9. Diamond short-circuit: IMPLEMENTS via one arm, zero warns despite an abandoned
    // unresolved arm

    // Pins DATABASE-HANDLER-HIERARCHY-4, DATABASE-HANDLER-HIERARCHY-10.
    @Test
    @DisplayName(
            "an entity proven IMPLEMENTS via one interface arm emits NO warn, even though a SIBLING "
                    + "arm is out-of-build and gets abandoned mid-walk — no warn leaks from the short-circuited arm")
    void engineEmitsNoWarnWhenImplementsShortCircuitsPastAnAbandonedUnresolvedSiblingArm(
            @TempDir Path classesDir) throws Exception {
        copyCompiledClassInto(classesDir, DiamondShortCircuitEntity.class);
        copyCompiledClassInto(classesDir, ProvingContract.class);
        // UnresolvedAncestorMarker.class is deliberately NOT copied, and hidden from the classpath
        // loader
        // below: its resolution genuinely fails and gets captured into TableHandler's one-slot
        // firstUnresolvedAncestor box BEFORE ProvingContract proves IMPLEMENTS — the abandoned-leg
        // case the
        // warn must never leak.
        CapturingLog log = new CapturingLog();

        assertThatCode(() ->
                        EngineTestClassLoaders.runEngine(
                                log, classesDir, hidingAncestors(UnresolvedAncestorMarker.class)))
                .as("IMPLEMENTS must never fail the build, regardless of an abandoned sibling arm")
                .doesNotThrowAnyException();

        assertThat(log.warns)
                .as(
                        "EntityReach.IMPLEMENTS short-circuits past the UNRESOLVED check entirely — the "
                                + "abandoned sibling arm's swallowed capture must never surface as a warn")
                .isEmpty();
    }

    // --- Fixture helpers (precedent: TableHandlerEngineIntegrationTest)
    // ----------------------------------

    /**
     * A real (non-mock) capturing {@link EngineLog}: it records every {@code info}/{@code warn} line so a
     * test can assert which lines were emitted. Mocking is reserved for infrastructure boundaries; a sink
     * this trivial is better verified with a real fake (precedent: {@code KekropEngineNeighborLoadSummaryTest}'s
     * {@code CapturingLog}).
     */
    private static final class CapturingLog implements EngineLog {
        // Symmetric recording fixture: both channels are captured so any test can assert either;
        // every
        // test here asserts on `warns`, so `infos` is written but deliberately not queried
        // (precedent:
        // KekropEngineNeighborLoadSummaryTest's CapturingLog).
        @SuppressWarnings("MismatchedQueryAndUpdateOfCollection")
        @NotNull
        final List<String> infos = new ArrayList<>();

        @NotNull final List<String> warns = new ArrayList<>();

        @Override
        public void info(@NotNull String message) {
            infos.add(message);
        }

        @Override
        public void warn(@NotNull String message) {
            warns.add(message);
        }
    }

    /**
     * Returns a {@link ClassLoader} wrapping this test class's own classloader with the given {@code
     * ancestors}' {@code .class} resources hidden (see the class Javadoc's "Ancestor
     * isolation" note): a scenario passing this as {@code EngineInput}'s classLoader gets the same
     * "genuinely absent from classesDir AND the compile classpath" simulation these tests had before
     * {@code ClassWorld.loadNeighbor} gained its classpath fallback. Only resource lookups
     * ({@code getResource}/{@code getResourceAsStream}) for the named ancestors are affected; everything
     * else — including {@code ServiceLoader} discovery of {@code TableHandler} itself — delegates to the
     * real test classloader unchanged.
     */
    @NotNull
    private java.net.URLClassLoader hidingAncestors(@NotNull Class<?>... ancestors) {
        return new AncestorHidingClassLoader(getClass().getClassLoader(), ancestors);
    }

    /**
     * Delegates every resource lookup to its parent EXCEPT for the {@code .class} resource of each
     * caller-supplied {@code hidden} class, which it always reports absent — the same shape the
     * hierarchy walk sees for an ancestor that is genuinely outside both {@code classesDir} and the real
     * compile classpath (classpath fallback would otherwise find these ancestors on this JVM's
     * own test classpath, since they are ordinary compiled test-fixture classes, not a real out-of-project
     * dependency). Class loading itself is untouched — only {@link #getResource(String)} is overridden,
     * which {@link ClassLoader#getResourceAsStream(String)} calls internally, so both are covered.
     */
    private static final class AncestorHidingClassLoader extends java.net.URLClassLoader {
        @NotNull private final Set<String> hiddenResources;

        AncestorHidingClassLoader(@NotNull ClassLoader parent, @NotNull Class<?>... hidden) {
            super(new java.net.URL[0], parent);
            Set<String> resources = new HashSet<>();
            for (Class<?> type : hidden) {
                resources.add(type.getName().replace('.', '/') + ".class");
            }
            this.hiddenResources = Set.copyOf(resources);
        }

        @Override
        public URL getResource(String name) {
            if (hiddenResources.contains(name)) {
                return null;
            }
            return super.getResource(name);
        }
    }

    /**
     * Copies the already-compiled {@code .class} of {@code type} from the test classpath into
     * {@code classesDir}, preserving its package path, and returns the written file (precedent:
     * {@code TableHandlerEngineIntegrationTest}).
     */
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
     * Writes {@code type}'s REAL compiled {@code .class} bytes at the path it would occupy in
     * {@code classesDir}, except with its {@code CorruptibleBaseEntity#touch} method's {@code Code}
     * attribute internally corrupted ({@link #corruptMethodCodeLength}) — simulating a present-but-unreadable
     * ancestor {@code .class} file, the second of's two documented {@code EngineException} causes
     * ({@code TableHandler.neighborOrNull}'s Javadoc).
     * <p>
     * The caller passes a directory the test puts on the run's compile classpath, NOT the scanned classes
     * folder: the engine scans every {@code .class} file under the folder up front and the annotation
     * probe parses each method with its body, so a body-corrupt class there fails the whole run at the scan
     * (FRAMEWORK-MATCHING-5) before {@code TableHandler} could catch anything through
     * {@code Context.neighbor(String)}. A classpath ancestor is never scanned; its first read is the full
     * read of {@code Context.neighbor(String)}, which decodes the (now bogus, far-too-large) declared
     * {@code code_length} and throws.
     */
    @NotNull
    private Path writeCorruptClassFileAt(@NotNull Path classesDir, @NotNull Class<?> type)
            throws Exception {
        String resource = type.getName().replace('.', '/') + ".class";
        Path target = classesDir.resolve(resource);
        Files.createDirectories(target.getParent());
        byte[] original;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as("compiled .class for " + type.getName()).isNotNull();
            original = in.readAllBytes();
        }
        Files.write(target, corruptMethodCodeLength(original, "touch"));
        return target;
    }

    // --- Minimal classfile parsing: the "corrupt the default constructor's Code"
    // fixture technique this replaces relied on an opcode-BYTE-SEQUENCE match ('aload_0 ;
    // invokespecial ;
    // return', the canonical implicit default constructor body) to locate the bytes to corrupt.
    // That
    // technique located REAL bytes but corrupted the WRONG member: kekrop-bytecode's
    // ClassModelVisitor never
    // routes <init>/<clinit> through a full read (the opaque-body contract — it reads them from the
    // method header alone and never decodes their Code attribute), so the corruption was silently
    // never decoded and Context.neighbor(...) never
    // threw. Locating the target by walking the REAL constant-pool/method_info/Code structure by
    // method
    // NAME, below, cannot repeat that class of mistake — it corrupts exactly the Code attribute a
    // real
    // read actually decodes, whichever concrete method the caller names.

    private static final int CONSTANT_UTF8 = 1;
    private static final int CONSTANT_INTEGER = 3;
    private static final int CONSTANT_FLOAT = 4;
    private static final int CONSTANT_LONG = 5;
    private static final int CONSTANT_DOUBLE = 6;
    private static final int CONSTANT_CLASS = 7;
    private static final int CONSTANT_STRING = 8;
    private static final int CONSTANT_FIELDREF = 9;
    private static final int CONSTANT_METHODREF = 10;
    private static final int CONSTANT_INTERFACE_METHODREF = 11;
    private static final int CONSTANT_NAME_AND_TYPE = 12;
    private static final int CONSTANT_METHOD_HANDLE = 15;
    private static final int CONSTANT_METHOD_TYPE = 16;
    private static final int CONSTANT_DYNAMIC = 17;
    private static final int CONSTANT_INVOKE_DYNAMIC = 18;
    private static final int CONSTANT_MODULE = 19;
    private static final int CONSTANT_PACKAGE = 20;

    /**
     * Locates the declared method named {@code methodName} (a plain, concrete, non-abstract, non-native
     * method — the only member kind a full read actually decodes into a body,
     * {@link CorruptibleBaseEntity}'s Javadoc) by walking the REAL class-file structure — constant pool,
     * then the {@code methods} table, then that method's {@code Code} attribute (JVMS §4.5–§4.7.3) — and
     * overwrites the located {@code Code} attribute's inner {@code code_length} field with a value far
     * larger than the actual bytes available, so a full read runs off the end of the array and throws.
     * The attribute's OUTER {@code attribute_length} is left untouched ({@link #writeCorruptClassFileAt}'s
     * Javadoc says why the file is placed on the classpath rather than scanned).
     *
     * @param classBytes the real, well-formed compiled bytes to corrupt (never mutated in place)
     * @param methodName the declared method whose {@code Code} attribute is corrupted
     * @return a corrupted copy of {@code classBytes}
     */
    private static byte @NotNull [] corruptMethodCodeLength(
            byte @NotNull [] classBytes, @NotNull String methodName) {
        byte[] corrupted = classBytes.clone();
        int offset = 8; // magic(u4) + minor_version(u2) + major_version(u2)

        int constantPoolCount = readU2(corrupted, offset);
        offset += 2;
        Map<Integer, String> utf8ByIndex = new HashMap<>();
        for (int index = 1; index < constantPoolCount; index++) {
            int tag = corrupted[offset] & 0xFF;
            offset += 1;
            switch (tag) {
                case CONSTANT_UTF8 -> {
                    int length = readU2(corrupted, offset);
                    offset += 2;
                    utf8ByIndex.put(
                            index, new String(corrupted, offset, length, StandardCharsets.UTF_8));
                    offset += length;
                }
                case CONSTANT_INTEGER,
                        CONSTANT_FLOAT,
                        CONSTANT_FIELDREF,
                        CONSTANT_METHODREF,
                        CONSTANT_INTERFACE_METHODREF,
                        CONSTANT_NAME_AND_TYPE,
                        CONSTANT_DYNAMIC,
                        CONSTANT_INVOKE_DYNAMIC ->
                        offset += 4;
                case CONSTANT_LONG, CONSTANT_DOUBLE -> {
                    offset += 8;
                    index++; // a long/double entry occupies TWO constant-pool slots (JVMS §4.4.5).
                }
                case CONSTANT_CLASS,
                        CONSTANT_STRING,
                        CONSTANT_METHOD_TYPE,
                        CONSTANT_MODULE,
                        CONSTANT_PACKAGE ->
                        offset += 2;
                case CONSTANT_METHOD_HANDLE -> offset += 3;
                default ->
                        throw new IllegalStateException(
                                "unsupported constant-pool tag "
                                        + tag
                                        + " at index "
                                        + index
                                        + " — fixture shape changed?");
            }
        }

        offset += 6; // access_flags(u2) + this_class(u2) + super_class(u2)
        int interfacesCount = readU2(corrupted, offset);
        offset += 2 + interfacesCount * 2;

        offset = skipMembers(corrupted, offset); // fields_count + fields[]

        int methodsCount = readU2(corrupted, offset);
        offset += 2;
        for (int m = 0; m < methodsCount; m++) {
            offset += 2; // access_flags
            int nameIndex = readU2(corrupted, offset);
            offset += 2;
            offset += 2; // descriptor_index
            String name = utf8ByIndex.get(nameIndex);
            int attributesCount = readU2(corrupted, offset);
            offset += 2;
            for (int a = 0; a < attributesCount; a++) {
                int attributeNameIndex = readU2(corrupted, offset);
                offset += 2;
                long attributeLength = readU4(corrupted, offset);
                offset += 4;
                String attributeName = utf8ByIndex.get(attributeNameIndex);
                if (methodName.equals(name) && "Code".equals(attributeName)) {
                    int codeLengthOffset = offset + 4; // + max_stack(u2) + max_locals(u2)
                    corrupted[codeLengthOffset] = 0x7F;
                    corrupted[codeLengthOffset + 1] = (byte) 0xFF;
                    corrupted[codeLengthOffset + 2] = (byte) 0xFF;
                    corrupted[codeLengthOffset + 3] = (byte) 0xFF;
                    return corrupted;
                }
                offset += (int) attributeLength;
            }
        }
        throw new IllegalStateException(
                "could not locate method '"
                        + methodName
                        + "'s Code attribute — fixture shape changed?");
    }

    /**
     * Skips one {@code field_info}/{@code method_info}-shaped member table (JVMS §4.5/§4.6 share the same
     * {@code access_flags/name_index/descriptor_index/attributes} shape) starting at {@code offset}
     * (pointing at its {@code _count} field), returning the offset immediately past it. Used to skip the
     * {@code fields} table so {@link #corruptMethodCodeLength} can reach the {@code methods} table without
     * having to interpret any field attribute.
     */
    private static int skipMembers(byte @NotNull [] bytes, int offset) {
        int count = readU2(bytes, offset);
        offset += 2;
        for (int i = 0; i < count; i++) {
            offset += 6; // access_flags(u2) + name_index(u2) + descriptor_index(u2)
            int attributesCount = readU2(bytes, offset);
            offset += 2;
            for (int a = 0; a < attributesCount; a++) {
                offset += 2; // attribute_name_index
                long attributeLength = readU4(bytes, offset);
                offset += 4 + (int) attributeLength;
            }
        }
        return offset;
    }

    private static int readU2(byte @NotNull [] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
    }

    private static long readU4(byte @NotNull [] bytes, int offset) {
        return ((bytes[offset] & 0xFFL) << 24)
                | ((bytes[offset + 1] & 0xFFL) << 16)
                | ((bytes[offset + 2] & 0xFFL) << 8)
                | (bytes[offset + 3] & 0xFFL);
    }
}
