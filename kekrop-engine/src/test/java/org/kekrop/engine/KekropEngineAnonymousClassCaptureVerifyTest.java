package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.gap3a.IntProducer;
import org.kekrop.engine.gap3b.ConditionalCaptureDesugarHandler;
import org.kekrop.engine.gap3b.EnclosingFieldCaptureHandler;
import org.kekrop.engine.gap3b.EnclosingMethodCaptureHandler;
import org.kekrop.engine.gap3b.EnclosingThisCaptureHandler;
import org.kekrop.engine.gap3b.IfStatementCaptureDesugarHandler;
import org.kekrop.engine.gap3b.TwoCaptureDesugarHandler;

/**
 * <b>Capture VERIFY</b> end-to-end suite. It closes the coverage
 * the impl deferred, driving a live {@link KekropEngine#run(EngineInput)} for each shape:
 * <ul>
 *   <li><b>Enclosing-instance capture is fail-closed.</b> A generated body that references the enclosing
 *       <i>instance</i> — a bare {@code this}, an enclosing instance field, or an unqualified enclosing
 *       instance-method call — must be rejected fast with a located {@link EngineException} deferring it to
 *       the capture desugar, and <b>no</b> outer or satellite class may be written. This pins the fail-closed boundary:
 *       the model cannot denote an enclosing {@code this} distinct from the satellite's own {@code this}, so
 *       such a body must never be silently captured or miscompiled.</li>
 *   <li><b>Multiple captures flow through in order.</b> A body capturing two enclosing values (a local and a
 *       parameter) in {@code x - p} must desugar so both land in the right synthetic constructor parameters and
 *       the runtime result reflects both (subtraction is order-sensitive).</li>
 *   <li><b>Capture nested deeper.</b> A capture buried inside a {@code ConditionalExpression} or an
 *       {@code IfStatement} branch — not a flat return — must desugar and execute correctly.</li>
 * </ul>
 * <p>
 * Every succeeding case goes through the mandatory generated-bytecode gate (AGENTS.md Part 2 §1): both emitted
 * classes (the rewritten outer and the synthesized satellite) pass {@link BytecodeAssertions} before being
 * loaded through a fresh {@link URLClassLoader}, instantiated, and invoked; the observed runtime value is the
 * oracle.
 */
@DisplayName("capture verify: enclosing-instance fail-fast, multiple captures, deep nesting")
class KekropEngineAnonymousClassCaptureVerifyTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();
    private static final String OUTER_PACKAGE_PATH = "org/kekrop/engine/gap3b";
    private static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    // --- (a) Enclosing-instance capture is fail-fast (the deferred fail-closed pin)
    // ---------------------

    @Nested
    @DisplayName("enclosing-instance capture is rejected fast, writing no outer and no satellite")
    class EnclosingInstanceCaptureIsFailClosed {

        // Pins ENGINE-DESUGAR-7.
        @Test
        @DisplayName(
                "bare enclosing `this` (ThisExpression) — located EngineException, nothing written")
        void enclosingThisIsRejectedFast(@TempDir Path classesDir, @TempDir Path serviceDir)
                throws Exception {
            assertRejectedWritingNothing(
                    classesDir,
                    serviceDir,
                    EnclosingThisCaptureHandler.class.getName(),
                    EnclosingThisCaptureHandler.OUTER_QNAME,
                    "ThisExpression");
        }

        // Pins ENGINE-DESUGAR-7.
        @Test
        @DisplayName(
                "enclosing instance field (FieldAccessorExpression on this) — located EngineException, nothing written")
        void enclosingFieldIsRejectedFast(@TempDir Path classesDir, @TempDir Path serviceDir)
                throws Exception {
            assertRejectedWritingNothing(
                    classesDir,
                    serviceDir,
                    EnclosingFieldCaptureHandler.class.getName(),
                    EnclosingFieldCaptureHandler.OUTER_QNAME,
                    "FieldAccessorExpression");
        }

        // Pins ENGINE-DESUGAR-7.
        @Test
        @DisplayName(
                "enclosing instance-method call (MethodInvocationExpression) — located EngineException, nothing written")
        void enclosingMethodIsRejectedFast(@TempDir Path classesDir, @TempDir Path serviceDir)
                throws Exception {
            assertRejectedWritingNothing(
                    classesDir,
                    serviceDir,
                    EnclosingMethodCaptureHandler.class.getName(),
                    EnclosingMethodCaptureHandler.OUTER_QNAME,
                    "MethodInvocationExpression");
        }

        /**
         * Runs one pass whose sole handled outer places an enclosing-instance-capturing body, and asserts the
         * run fails fast with a located {@link EngineException} that names the unsupported expression shape and
         * defers it to the capture desugar — and that neither the outer nor any satellite {@code .class} was
         * written (the rejection precedes the write side, so nothing partial leaks).
         */
        private void assertRejectedWritingNothing(
                @NotNull Path classesDir,
                @NotNull Path serviceDir,
                @NotNull String handlerFqn,
                @NotNull String outerQName,
                @NotNull String unsupportedShape)
                throws Exception {
            copyCompiledClassInto(classesDir, EditedAlpha.class);
            copyCompiledClassInto(classesDir, IntProducer.class);
            ClassLoader handlers = isolatedHandlers(serviceDir, handlerFqn);

            assertThatThrownBy(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)))
                    .isInstanceOf(EngineException.class)
                    .hasMessageContaining("unsupported expression")
                    .hasMessageContaining(unsupportedShape)
                    .hasMessageContaining("out of scope");

            assertNoOuterOrSatelliteWritten(classesDir, outerQName);
        }
    }

    // --- (b) Multiple captures flow through in the right order
    // ------------------------------------------

    // Pins ENGINE-DESUGAR-5.
    @Test
    @DisplayName(
            "two captures: make(int p){ int x=C; return new IntProducer(){ produce(){ return x - p; } }; } — both flow through, order preserved")
    void twoCapturesFlowThroughInOrder(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, IntProducer.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, TwoCaptureDesugarHandler.class.getName());

        // Act: one pass. make(int p) captures the local x and the parameter p in `x - p`.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: both emitted classes verify + load; make(int) invoked with an argument yields x -
        // argument,
        // and the synthesized satellite carries a two-parameter (int, int) constructor (both
        // captures landed).
        int argument = 1234;
        int expected = TwoCaptureDesugarHandler.LOCAL_VALUE - argument;
        SatelliteHandles handles = verifyAndLoad(classesDir, TwoCaptureDesugarHandler.OUTER_QNAME);
        try {
            Object produced =
                    handles.outer.getDeclaredMethod("make", int.class).invoke(null, argument);
            assertProducedValue(handles, produced, expected);

            Constructor<?>[] constructors = produced.getClass().getDeclaredConstructors();
            assertThat(constructors)
                    .as("exactly one synthetic constructor on the satellite")
                    .hasSize(1);
            assertThat(constructors[0].getParameterTypes())
                    .as(
                            "the synthetic constructor takes the two captures as (int val$x, int val$p)")
                    .containsExactly(int.class, int.class);
        } finally {
            handles.close();
        }
    }

    // --- (c) Capture nested deeper (conditional / if-branch)
    // --------------------------------------------

    // Pins ENGINE-DESUGAR-5.
    @Test
    @DisplayName(
            "capture inside a ConditionalExpression: produce(){ return (x > 0) ? x : -1; } — desugars, executes")
    void captureNestedInConditionalExecutes(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, IntProducer.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, ConditionalCaptureDesugarHandler.class.getName());

        new KekropEngine().run(new EngineInput(classesDir, handlers));

        assertNoArgFactoryProduces(
                classesDir,
                ConditionalCaptureDesugarHandler.OUTER_QNAME,
                ConditionalCaptureDesugarHandler.LOCAL_VALUE);
    }

    // Pins ENGINE-DESUGAR-5.
    @Test
    @DisplayName(
            "capture inside an IfStatement branch: produce(){ if (x > 0) { return x; } return -1; } — desugars, executes")
    void captureNestedInIfBranchExecutes(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, IntProducer.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, IfStatementCaptureDesugarHandler.class.getName());

        new KekropEngine().run(new EngineInput(classesDir, handlers));

        assertNoArgFactoryProduces(
                classesDir,
                IfStatementCaptureDesugarHandler.OUTER_QNAME,
                IfStatementCaptureDesugarHandler.LOCAL_VALUE);
    }

    // --- Oracle
    // -----------------------------------------------------------------------------------------

    /**
     * Verifies + loads the two emitted classes for a <b>no-argument</b> static {@code make()} factory, invokes
     * it, and asserts the hoisted {@code produce()} yields {@code expectedValue} — the captured value observed
     * through the full desugar → write → verify → load → invoke path.
     */
    private static void assertNoArgFactoryProduces(
            @NotNull Path classesDir, @NotNull String outerQName, int expectedValue)
            throws Exception {
        SatelliteHandles handles = verifyAndLoad(classesDir, outerQName);
        try {
            Object produced = handles.outer.getDeclaredMethod("make").invoke(null);
            assertProducedValue(handles, produced, expectedValue);
        } finally {
            handles.close();
        }
    }

    /**
     * Verifies structure + bytecode for the two emitted classes and loads them: asserts the outer and exactly
     * one nested satellite were written, both pass {@link BytecodeAssertions}, then reloads both through a fresh
     * {@link URLClassLoader} and returns the handles the per-factory oracle drives.
     */
    @NotNull
    private static SatelliteHandles verifyAndLoad(
            @NotNull Path classesDir, @NotNull String outerQName) throws Exception {
        String outerSimple = outerQName.substring(outerQName.lastIndexOf('.') + 1);
        Path pkgDir = classesDir.resolve(OUTER_PACKAGE_PATH);

        Path outerFile = pkgDir.resolve(outerSimple + ".class");
        assertThat(Files.exists(outerFile))
                .as("outer class %s written to disk", outerQName)
                .isTrue();
        Path satelliteFile = singleNestedClassFile(pkgDir, outerSimple);

        // Verifier gate (mandatory): BOTH emitted classes pass ClassFile.verify before any load.
        BytecodeAssertions.assertValid(Files.readAllBytes(outerFile));
        BytecodeAssertions.assertValid(Files.readAllBytes(satelliteFile));

        String satelliteBinaryName = binaryNameOf(classesDir, satelliteFile);
        assertThat(satelliteBinaryName)
                .as("satellite is a named nested class of the outer (Outer$anonN)")
                .startsWith(outerQName + "$");

        URL[] urls = {classesDir.toUri().toURL()};
        URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader());
        Class<?> outer = Class.forName(outerQName, true, loader);
        Class<?> supertype = Class.forName(SUPERTYPE_QNAME, true, loader);
        return new SatelliteHandles(loader, outer, supertype, satelliteBinaryName);
    }

    /**
     * Asserts the loaded factory result: a live instance whose runtime class is the synthesized satellite,
     * which is-a {@code IntProducer}, and whose hoisted {@code produce()} returns {@code expectedValue}.
     */
    private static void assertProducedValue(
            @NotNull SatelliteHandles handles, @NotNull Object produced, int expectedValue)
            throws Exception {
        assertThat(produced).as("make() returns a live instance of the satellite").isNotNull();
        assertThat(produced.getClass().getName())
                .as("the instance's runtime class is the synthesized nested satellite")
                .isEqualTo(handles.satelliteBinaryName);
        assertThat(handles.supertype.isAssignableFrom(produced.getClass()))
                .as("the satellite is a subtype of IntProducer")
                .isTrue();
        Object result = produced.getClass().getMethod("produce").invoke(produced);
        assertThat(result)
                .as("the hoisted produce() body yields the captured value")
                .isEqualTo(expectedValue);
    }

    /** Asserts no outer and no satellite {@code .class} was written under the outer's package for {@code outerQName}. */
    private static void assertNoOuterOrSatelliteWritten(
            @NotNull Path classesDir, @NotNull String outerQName) throws IOException {
        Path pkgDir = classesDir.resolve(OUTER_PACKAGE_PATH);
        String outerSimple = outerQName.substring(outerQName.lastIndexOf('.') + 1);
        assertThat(Files.exists(pkgDir.resolve(outerSimple + ".class")))
                .as("no outer written for the rejected enclosing-instance-capture outer")
                .isFalse();
        if (Files.exists(pkgDir)) {
            try (Stream<Path> entries = Files.list(pkgDir)) {
                assertThat(entries.map(p -> p.getFileName().toString()))
                        .as(
                                "no satellite written for the rejected enclosing-instance-capture outer")
                        .noneMatch(name ->
                                name.startsWith(outerSimple + "$") && name.endsWith(".class"));
            }
        }
    }

    /** The reloaded handles the per-factory oracle drives; closes the loader when done. */
    private record SatelliteHandles(
            @NotNull URLClassLoader loader,
            @NotNull Class<?> outer,
            @NotNull Class<?> supertype,
            @NotNull String satelliteBinaryName) {
        void close() throws IOException {
            loader.close();
        }
    }

    // --- Fixture helpers (mirror KekropEngineAnonymousClassCaptureDesugarWriteBackTest)
    // -----------------

    /**
     * Returns the single {@code <outerSimple>$*.class} file written under {@code pkgDir} — the synthesized
     * nested satellite — asserting exactly one exists.
     */
    @NotNull
    private static Path singleNestedClassFile(@NotNull Path pkgDir, @NotNull String outerSimple)
            throws IOException {
        String prefix = outerSimple + "$";
        try (Stream<Path> entries = Files.list(pkgDir)) {
            List<Path> nested =
                    entries.filter(
                                    p -> {
                                        String name = p.getFileName().toString();
                                        return name.startsWith(prefix) && name.endsWith(".class");
                                    })
                            .toList();
            assertThat(nested)
                    .as(
                            "exactly one synthesized nested satellite %s$….class under %s",
                            outerSimple, pkgDir)
                    .hasSize(1);
            return nested.getFirst();
        }
    }

    /** Derives the binary name (dots + binary {@code $}) of a {@code .class} file relative to {@code classesDir}. */
    @NotNull
    private static String binaryNameOf(@NotNull Path classesDir, @NotNull Path classFile) {
        String relative = classesDir.relativize(classFile).toString().replace('\\', '/');
        return relative.substring(0, relative.length() - ".class".length()).replace('/', '.');
    }

    @NotNull
    private ClassLoader isolatedHandlers(@NotNull Path serviceDir, @NotNull String... handlerFqns)
            throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handlerFqns));
        return new IsolatingServiceClassLoader(
                getClass().getClassLoader(), HANDLER_SERVICE, serviceFile.toUri().toURL());
    }

    @NotNull
    private Path copyCompiledClassInto(@NotNull Path classesDir, @NotNull Class<?> type)
            throws IOException {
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
     * A class loader that serves a single caller-supplied URL for one service-registration resource and
     * otherwise delegates, so the listed handler resolves against the real test classpath while only the
     * {@code META-INF/services} lookup is overridden.
     */
    private static final class IsolatingServiceClassLoader extends ClassLoader {
        @NotNull private final String serviceResourceName;
        @NotNull private final URL serviceUrl;

        IsolatingServiceClassLoader(
                @NotNull ClassLoader parent,
                @NotNull String serviceResourceName,
                @NotNull URL serviceUrl) {
            super(parent);
            this.serviceResourceName = serviceResourceName;
            this.serviceUrl = serviceUrl;
        }

        @Override
        public Enumeration<URL> getResources(String name) throws IOException {
            if (serviceResourceName.equals(name)) {
                return Collections.enumeration(Collections.singletonList(serviceUrl));
            }
            return super.getResources(name);
        }
    }
}
