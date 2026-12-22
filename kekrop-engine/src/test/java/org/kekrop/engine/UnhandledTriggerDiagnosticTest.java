package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.kekrop.engine.TriggerTestSupport.copyCompiledClassInto;
import static org.kekrop.engine.TriggerTestSupport.isolatedHandlers;
import static org.kekrop.engine.TriggerTestSupport.noHandlers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.TriggerTestSupport.CapturingLog;
import org.kekrop.engine.diag.PlainAnnotatedTarget;
import org.kekrop.engine.diag.SecondTriggerTarget;
import org.kekrop.engine.diag.TriggerHandler;
import org.kekrop.engine.diag.TriggerMarked;
import org.kekrop.engine.diag.TriggerTarget;

/**
 * The black-box oracle for the unhandled-trigger diagnostic in {@link KekropEngine#run(EngineInput)}.
 * <p>
 * <b>What it pins.</b> When a scanned class carries a Kekrop trigger annotation (one whose type is
 * meta-annotated with {@code @KekropTrigger}) for which <b>no</b> handler is loaded, the engine emits one
 * clear WARN via the injected {@link EngineLog} naming the unhandled annotation's FQN — the worst silent
 * failure (annotation present, handler dependency forgotten) surfaced cheaply on the existing cheap-path
 * early-exit. The five Bucket-A invariants from the task:
 * <ol>
 *   <li>a {@code @KekropTrigger} annotation with no loaded handler &rarr; exactly one WARN (containing the
 *       annotation FQN);</li>
 *   <li>an ordinary annotation (no {@code @KekropTrigger} marker) &rarr; silence (no false positive);</li>
 *   <li>the handler IS loaded for that annotation &rarr; no WARN, and the probe-first / chain behaviour
 *       does not regress (the handler's edit still lands);</li>
 *   <li>the same unhandled trigger annotation on two classes &rarr; exactly one WARN (per-FQN dedup within
 *       a run);</li>
 *   <li>the trigger annotation's type is absent from the run's classpath &rarr; silence, and the run does
 *       not throw (best-effort: a diagnostic must never fail a build that would otherwise succeed).</li>
 * </ol>
 * <b>Wiring.</b> The tests inject a capturing {@link EngineLog} through the additive
 * {@code KekropEngine(EngineLog)} constructor (the no-arg one stays, defaulting to the console log), and
 * control exactly which handlers are loaded via an {@code IsolatingServiceClassLoader} (the same isolation
 * pattern as {@code KekropEngineChainTest}), so the real test-classpath handler registrations never leak in.
 * Fixtures are real compiled classes (no bytecode library on the engine test classpath); {@code kekrop-api} is on the
 * <b>test</b> classpath only, so {@link TriggerMarked} carries {@code @KekropTrigger} in its bytecode while
 * the production engine keeps referencing the marker by FQN string with no compile dependency on it.
 * <p>
 * The test is written against the {@code KekropEngine(EngineLog)} constructor and the WARN diagnostic.
 */
@DisplayName("KekropEngine.run WARNs once per unhandled @KekropTrigger annotation")
class UnhandledTriggerDiagnosticTest {

    // --- (1) unhandled trigger annotation -> exactly one WARN naming its FQN
    // -------------------------

    // Pins ENGINE-DIAGNOSTIC-2.
    // Pins FRAMEWORK-MATCHING-8
    @Test
    @DisplayName(
            "a @KekropTrigger annotation with no loaded handler yields exactly one WARN naming its FQN")
    void unhandledTriggerAnnotationYieldsOneWarnNamingItsFqn(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage a class carrying @TriggerMarked (a @KekropTrigger), with NO handler
        // loaded.
        copyCompiledClassInto(classesDir, TriggerTarget.class);
        CapturingLog log = new CapturingLog();
        ClassLoader handlers = noHandlers(serviceDir);

        // Act.
        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        // Assert: exactly one WARN, and it names the unhandled trigger annotation's FQN.
        assertThat(log.warns).hasSize(1);
        assertThat(log.warns.getFirst()).contains(TriggerMarked.class.getName());
        // ... and it names the class file and hints at the forgotten handler dependency.
        assertThat(log.warns.getFirst())
                .contains("TriggerTarget.class")
                .contains("missing dependency");
    }

    // --- (2) ordinary annotation -> no WARN (no false positive)
    // --------------------------------------

    // Pins ENGINE-DIAGNOSTIC-2.
    @Test
    @DisplayName("an ordinary (non-@KekropTrigger) annotation yields no WARN")
    void ordinaryAnnotationYieldsNoWarn(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: stage a class carrying only @PlainMarker (NOT a @KekropTrigger), no handler
        // loaded.
        copyCompiledClassInto(classesDir, PlainAnnotatedTarget.class);
        CapturingLog log = new CapturingLog();
        ClassLoader handlers = noHandlers(serviceDir);

        // Act.
        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        // Assert: the annotation is not a trigger, so the diagnostic must stay silent.
        assertThat(log.warns).isEmpty();
    }

    // --- (3) handler IS loaded -> no WARN, and the model path still applies the edit
    // -----------------

    // Pins ENGINE-DIAGNOSTIC-5.
    @Test
    @DisplayName(
            "when the handler IS loaded for the trigger annotation, no WARN is emitted and its edit lands")
    void loadedHandlerSilencesTheDiagnosticAndStillApplies(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage the trigger-marked class AND load its handler. The class now goes to the
        // model
        // path, never the cheap-path diagnostic site, so there must be no WARN — and the handler's
        // edit
        // must still land (no regression of the probe-first pre-filter / chain).
        copyCompiledClassInto(classesDir, TriggerTarget.class);
        CapturingLog log = new CapturingLog();
        ClassLoader handlers = isolatedHandlers(serviceDir, TriggerHandler.class.getName());

        // Act.
        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        // Assert: no WARN (a handler owns the annotation) ...
        assertThat(log.warns).isEmpty();
        // ... and the handler's generated method is present on the regenerated class (no
        // regression).
        assertThat(declaredMethodNames(classesDir, TriggerTarget.class))
                .contains(TriggerHandler.METHOD_NAME);
    }

    // --- (4) same trigger annotation on two classes -> exactly ONE WARN (per-FQN dedup)
    // --------------

    // Pins ENGINE-DIAGNOSTIC-3.
    @Test
    @DisplayName(
            "the same unhandled trigger annotation on two classes yields exactly one WARN (per-FQN dedup)")
    void sameTriggerOnTwoClassesYieldsOneWarn(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: stage TWO classes both carrying @TriggerMarked, with no handler loaded.
        copyCompiledClassInto(classesDir, TriggerTarget.class);
        copyCompiledClassInto(classesDir, SecondTriggerTarget.class);
        CapturingLog log = new CapturingLog();
        ClassLoader handlers = noHandlers(serviceDir);

        // Act.
        new KekropEngine(log).run(new EngineInput(classesDir, handlers));

        // Assert: the per-FQN warned-set dedupes within a run -> one WARN for the FQN, not one per
        // class.
        assertThat(log.warns).hasSize(1);
        assertThat(log.warns.getFirst()).contains(TriggerMarked.class.getName());
    }

    // --- (5) trigger annotation type absent from the classpath -> silence, no failure
    // ----------------

    // Pins ENGINE-DIAGNOSTIC-4.
    @Test
    @DisplayName(
            "an unresolvable trigger annotation type is silently skipped: no WARN and no failure")
    void absentTriggerAnnotationTypeIsSilentlySkipped(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage the trigger-marked TARGET on disk (so the probe still surfaces
        // @TriggerMarked's
        // FQN from the target's own bytes), but give the engine a class loader whose
        // getResourceAsStream
        // returns null for @TriggerMarked's .class resource — modelling the annotation type being
        // absent
        // from the run's classpath. The engine cannot probe the annotation for @KekropTrigger, so
        // it must
        // silently skip it (no WARN) and the run must not throw (the diagnostic is best-effort).
        copyCompiledClassInto(classesDir, TriggerTarget.class);
        CapturingLog log = new CapturingLog();
        String hiddenResource = TriggerMarked.class.getName().replace('.', '/') + ".class";
        ClassLoader handlers =
                new HidingResourceClassLoader(noHandlers(serviceDir), hiddenResource);

        // Act + Assert: silent and non-failing.
        assertThatCode(() -> new KekropEngine(log).run(new EngineInput(classesDir, handlers)))
                .doesNotThrowAnyException();
        assertThat(log.warns).isEmpty();
    }

    /**
     * Reads the (possibly regenerated) {@code .class} of {@code type} back from {@code classesDir} through
     * {@code kekrop-bytecode} and returns its declared-method names. Used by the "handler loaded" test to prove
     * the model path still applied the handler's edit (no regression).
     */
    @NotNull
    private static List<String> declaredMethodNames(
            @NotNull Path classesDir, @NotNull Class<?> type) throws IOException {
        Path classFile = classesDir.resolve(type.getName().replace('.', '/') + ".class");
        org.kekrop.model.ast.class_.plain.KekropPlainClass regenerated =
                (org.kekrop.model.ast.class_.plain.KekropPlainClass)
                        new org.kekrop.bytecode.BytecodeMapper()
                                .read(Files.readAllBytes(classFile));
        List<String> names = new ArrayList<>();
        for (org.kekrop.model.ast.method.plain.KekropPlainMethod method :
                regenerated.getDeclaredMethods()) {
            names.add(method.getName());
        }
        return names;
    }

    /**
     * A class loader that hides exactly one resource: {@link #getResourceAsStream(String)} returns
     * {@code null} for the hidden resource name while delegating everything else to its parent. It models
     * a trigger annotation TYPE being absent from the run's classpath — the engine resolves an annotation's
     * own {@code .class} via {@code input.classLoader().getResourceAsStream(...)}, and a {@code null} there
     * means "annotation type unavailable", which the best-effort diagnostic must silently skip.
     */
    private static final class HidingResourceClassLoader extends ClassLoader {
        @NotNull private final String hiddenResource;

        HidingResourceClassLoader(@NotNull ClassLoader parent, @NotNull String hiddenResource) {
            super(parent);
            this.hiddenResource = hiddenResource;
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            if (hiddenResource.equals(name)) {
                return null;
            }
            return super.getResourceAsStream(name);
        }
    }
}
