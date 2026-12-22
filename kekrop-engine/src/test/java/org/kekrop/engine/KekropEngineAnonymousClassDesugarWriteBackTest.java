package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.gap3a.AbstractIntProducer;
import org.kekrop.engine.gap3a.AnonCapturingDesugarHandler;
import org.kekrop.engine.gap3a.AnonClassDesugarHandler;
import org.kekrop.engine.gap3a.AnonCrossPackagePackagePrivateCtorHandler;
import org.kekrop.engine.gap3a.AnonInterfaceDesugarHandler;
import org.kekrop.engine.gap3a.AnonJdkInterfaceDesugarHandler;
import org.kekrop.engine.gap3a.AnonLocalVariableDesugarHandler;
import org.kekrop.engine.gap3a.AnonMethodArgumentDesugarHandler;
import org.kekrop.engine.gap3a.IntProducer;
import org.kekrop.engine.gap3a.other.PackagePrivateCtorProducer;

/**
 * The <b>non-capturing anonymous-class desugar</b> end-to-end execution oracle.
 * A handler-generated method body creates a <b>non-capturing</b> anonymous class
 * ({@code new T(){ int produce(){ return C; } }}, where the body references nothing from the enclosing
 * scope). The engine must, during a live {@link KekropEngine#run(EngineInput)}:
 * <ol>
 *   <li>resolve — via the Class-File API on the build classpath, never classloading — whether {@code T} is an interface
 *       or a class, and its super-constructor;</li>
 *   <li>hoist the anonymous body <b>verbatim</b> into a named synthetic nested satellite class
 *       {@code Outer$anonN} ({@code extends Object implements T} for an interface, {@code extends T} for a
 *       class), wiring a single {@code InnerClasses} entry on each of the outer and the satellite so
 *       {@code BytecodeAssertions} is satisfied (the satellite also joins the outer class's nest, specified
 *       by {@code KekropEngineNestWriteBackTest});</li>
 *   <li>repoint the {@code new T(args){body}} node to {@code new Outer$anonN(args)} at the call site;</li>
 *   <li>register the satellite for write-back (born-changed, no original bytes, generated body lowered by
 *       {@code write}, the path).</li>
 * </ol>
 * <p>
 * The oracle asserts <b>both</b> emitted classes: the rewritten call site ({@code Outer.make()} now returns
 * {@code new Outer$anonN()}) <b>and</b> the emitted satellite nested class (it {@code is-a T} and its hoisted
 * {@code produce()} returns the modeled constant). Both are verified with {@link BytecodeAssertions} before
 * being loaded through a custom {@link URLClassLoader} and invoked (the mandatory generated-bytecode gate,
 * AGENTS.md Part 2 §1). Two branches are pinned: an <b>interface</b> supertype ({@link IntProducer}) and a
 * <b>class</b> supertype ({@link AbstractIntProducer}).
 * <p>
 * <b>Desugar required.</b> Without the non-capturing desugar the generated body would still carry a
 * {@code NewExpression} with a body when it reaches the {@code kekrop-bytecode} write side, where
 * {@code emitNew} fails fast (the "anonymous-class body (new T(){...}) is a later sub-slice" message).
 * This suite checks that the desugar prevents that: the run completes and the output executes.
 */
@DisplayName("the engine hoists a non-capturing anonymous body into a named nested satellite class")
class KekropEngineAnonymousClassDesugarWriteBackTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();
    private static final String PACKAGE_PATH = "org/kekrop/engine/gap3a";

    // Pins ENGINE-DESUGAR-3.
    @Test
    @DisplayName(
            "interface supertype: new IntProducer(){...} → nested Outer$anonN implements IntProducer, executed")
    void nonCapturingInterfaceBodyIsHoistedToExecutableNestedClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage the handled trigger (@FeatureA), and copy T's .class in so the engine can
        // resolve
        // it via the Class-File API and the custom loader can link it at reload time.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, IntProducer.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, AnonInterfaceDesugarHandler.class.getName());

        // Act: one pass. The handler creates Outer with make() returning a non-capturing new
        // IntProducer(){...}.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: both the outer call site and the synthesized satellite round-trip to executable
        // bytecode.
        assertDesugaredToExecutableSatellite(
                classesDir,
                AnonInterfaceDesugarHandler.OUTER_QNAME,
                AnonInterfaceDesugarHandler.SUPERTYPE_QNAME,
                AnonInterfaceDesugarHandler.PRODUCED_VALUE);
    }

    // Pins ENGINE-DESUGAR-3.
    @Test
    @DisplayName(
            "class supertype: new AbstractIntProducer(){...} → nested ClassOuter$anonN extends it, executed")
    void nonCapturingClassBodyIsHoistedToExecutableNestedClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: same shape, but T is an abstract CLASS — exercising `extends T` + a `super()`
        // constructor.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, AbstractIntProducer.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, AnonClassDesugarHandler.class.getName());

        // Act: one pass. The handler creates ClassOuter with make() returning new
        // AbstractIntProducer(){...}.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: both the outer call site and the synthesized satellite round-trip to executable
        // bytecode.
        assertDesugaredToExecutableSatellite(
                classesDir,
                AnonClassDesugarHandler.OUTER_QNAME,
                AnonClassDesugarHandler.SUPERTYPE_QNAME,
                AnonClassDesugarHandler.PRODUCED_VALUE);
    }

    // Pins ENGINE-DESUGAR-3.
    @Test
    @DisplayName(
            "local-variable initializer: IntProducer local = new IntProducer(){...}; return local — hoisted, executed")
    void nonCapturingBodyInLocalVariableInitializerIsHoistedToExecutableNestedClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: the anonymous creation sits in a VariableDefinitionStatement initializer, not a
        // return —
        // pinning the (T) new Outer$anonN() CHECKCAST device in a non-return call-site position.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, IntProducer.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, AnonLocalVariableDesugarHandler.class.getName());

        // Act: one pass. make() assigns the anon to a local, then returns the local.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: the rewritten initializer + returned local round-trip to an executable satellite.
        assertDesugaredToExecutableSatellite(
                classesDir,
                AnonLocalVariableDesugarHandler.OUTER_QNAME,
                AnonLocalVariableDesugarHandler.SUPERTYPE_QNAME,
                AnonLocalVariableDesugarHandler.PRODUCED_VALUE);
    }

    // Pins ENGINE-DESUGAR-3.
    @Test
    @DisplayName(
            "method-argument position: return identity(new IntProducer(){...}) — hoisted in the arg, executed")
    void nonCapturingBodyInMethodArgumentPositionIsHoistedToExecutableNestedClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: the anonymous creation is the sole argument of an internal static call
        // identity(...), not a
        // bare return value — pinning the CHECKCAST device inside a MethodInvocationExpression
        // argument.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, IntProducer.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, AnonMethodArgumentDesugarHandler.class.getName());

        // Act: one pass. make() returns identity(new IntProducer(){...}); identity returns its
        // argument.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: the rewritten argument round-trips to an executable satellite returned unchanged
        // by identity.
        assertDesugaredToExecutableSatellite(
                classesDir,
                AnonMethodArgumentDesugarHandler.OUTER_QNAME,
                AnonMethodArgumentDesugarHandler.SUPERTYPE_QNAME,
                AnonMethodArgumentDesugarHandler.PRODUCED_VALUE);
    }

    // Pins ENGINE-DESUGAR-3.
    @Test
    @DisplayName(
            "JDK boot-classpath interface: new java.util.function.IntSupplier(){...} resolved via the Class-File API, executed")
    void nonCapturingJdkInterfaceSupertypeResolvedViaBootClasspathIsHoistedToExecutableNestedClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: T is a JDK java.base interface (IntSupplier). Its .class is DELIBERATELY not
        // copied in — the
        // desugar's the Class-File API T-kind resolver must find it off the boot classpath via
        // getResourceAsStream, never
        // classloading it. Only the handled trigger is staged.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, AnonJdkInterfaceDesugarHandler.class.getName());

        // Act: one pass. make() returns a non-capturing new IntSupplier(){ int getAsInt(){ return
        // V; } }.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: the satellite implements the JDK interface (resolved as an interface, not a
        // class) and its
        // hoisted getAsInt() — the interface's SAM — executes, linking IntSupplier through the
        // platform loader.
        assertDesugaredToExecutableSatellite(
                classesDir,
                AnonJdkInterfaceDesugarHandler.OUTER_QNAME,
                AnonJdkInterfaceDesugarHandler.SUPERTYPE_QNAME,
                AnonJdkInterfaceDesugarHandler.PRODUCED_VALUE,
                AnonJdkInterfaceDesugarHandler.SAM_NAME);
    }

    // Pins ENGINE-DESUGAR-5.
    @Test
    @DisplayName("capturing body (return enclosingLocal + 1) is desugared and executed")
    void capturingBodyNestedInBinaryOperationIsDesugaredAndExecuted(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: same shape as the interface oracle, but the produce() body captures an enclosing
        // local
        // buried inside a BinaryOperationExpression — the reference the rewrite must reach and
        // rebuild.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, IntProducer.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, AnonCapturingDesugarHandler.class.getName());

        // Act: one pass. make() declares `int enclosingLocal = CAPTURED_VALUE` and returns a
        // new IntProducer(){...} whose produce() returns `enclosingLocal + 1`.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: the capture desugar synthesizes the capture field + constructor, rewrites the
        // nested reference to a field
        // read, and passes the local at the new site — so produce() executes to `enclosingLocal +
        // 1`.
        assertDesugaredToExecutableSatellite(
                classesDir,
                AnonCapturingDesugarHandler.OUTER_QNAME,
                AnonCapturingDesugarHandler.SUPERTYPE_QNAME,
                AnonCapturingDesugarHandler.PRODUCED_VALUE);
    }

    // Pins ENGINE-DESUGAR-10.
    @Test
    @DisplayName(
            "cross-package package-private no-arg ctor is rejected fast (build fail, not IllegalAccessError at load)")
    void crossPackagePackagePrivateConstructorFailsFastBeforeWrite(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: T is a public CLASS in a DIFFERENT package (…gap3a.other) exposing only a
        // package-private
        // no-arg constructor. The satellite would live in the outer's package (…gap3a), so its
        // synthetic
        // super() cannot legally reach that constructor — the exact IllegalAccessError fail-fast
        // aims to convert into a build-time failure.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, PackagePrivateCtorProducer.class);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir, AnonCrossPackagePackagePrivateCtorHandler.class.getName());

        // Act + Assert: the run fails fast in the engine's accessibility check, not deep in the
        // bytecode write side,
        // and the message names the inaccessible constructor and the load-time error it prevents.
        assertThatThrownBy(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)))
                .hasMessageContaining(
                        "no no-arg constructor accessible from the satellite's package")
                .hasMessageContaining(AnonCrossPackagePackagePrivateCtorHandler.SUPERTYPE_QNAME)
                .hasMessageContaining("IllegalAccessError");

        // And no partial output leaked: no synthesized satellite was written for the rejected
        // outer.
        Path pkgDir = classesDir.resolve(PACKAGE_PATH);
        String outerSimple =
                AnonCrossPackagePackagePrivateCtorHandler.OUTER_QNAME.substring(
                        AnonCrossPackagePackagePrivateCtorHandler.OUTER_QNAME.lastIndexOf('.') + 1);
        try (Stream<Path> entries = Files.list(pkgDir)) {
            assertThat(entries.map(p -> p.getFileName().toString()))
                    .as("no satellite written for the rejected cross-package outer")
                    .noneMatch(
                            name -> name.startsWith(outerSimple + "$") && name.endsWith(".class"));
        }
    }

    // --- Oracle
    // -----------------------------------------------------------------------------------------

    /**
     * Asserts the full non-capturing-desugar outcome for one outer class: the outer {@code .class} and exactly one nested
     * satellite {@code Outer$…} were written; both pass {@link BytecodeAssertions}; and, once loaded, the
     * outer's static {@code make()} returns a live instance that <b>is-a {@code T}</b>, whose runtime class
     * is exactly the synthesized nested satellite, and whose hoisted {@code produce()} returns
     * {@code expectedValue}.
     */
    private static void assertDesugaredToExecutableSatellite(
            @NotNull Path classesDir,
            @NotNull String outerQName,
            @NotNull String supertypeQName,
            int expectedValue)
            throws Exception {
        // The in-project supertype fixtures model the SAM as produce(); the JDK-supertype case
        // overrides this.
        assertDesugaredToExecutableSatellite(
                classesDir, outerQName, supertypeQName, expectedValue, "produce");
    }

    /**
     * As {@link #assertDesugaredToExecutableSatellite(Path, String, String, int)}, but invokes the hoisted
     * single abstract method by {@code samMethodName} — used when the supertype's SAM is not {@code produce}
     * (e.g. a JDK {@code java.util.function.IntSupplier} whose SAM is {@code getAsInt}).
     */
    private static void assertDesugaredToExecutableSatellite(
            @NotNull Path classesDir,
            @NotNull String outerQName,
            @NotNull String supertypeQName,
            int expectedValue,
            @NotNull String samMethodName)
            throws Exception {
        String outerSimple = outerQName.substring(outerQName.lastIndexOf('.') + 1);
        Path pkgDir = classesDir.resolve(PACKAGE_PATH);

        // Structure: the outer class and exactly one synthetic nested satellite (Outer$…) were
        // written.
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

        // Execution oracle: reload both classes and drive the rewritten call site.
        URL[] urls = {classesDir.toUri().toURL()};
        try (URLClassLoader loader =
                new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            Class<?> outer = Class.forName(outerQName, true, loader);
            Class<?> supertype = Class.forName(supertypeQName, true, loader);

            // Rewritten call site: `make()` now runs `new Outer$anonN()` and returns it.
            Object produced = outer.getDeclaredMethod("make").invoke(null);
            assertThat(produced).as("make() returns a live instance of the satellite").isNotNull();

            // The emitted satellite: its runtime type is the synthesized nested class, and it IS-A
            // T
            // (the extends/implements decision the engine resolved for T via the Class-File API).
            assertThat(produced.getClass().getName())
                    .as("the instance's runtime class is the synthesized nested satellite")
                    .isEqualTo(satelliteBinaryName);
            assertThat(supertype.isAssignableFrom(produced.getClass()))
                    .as("the satellite is a subtype of T (%s)", supertypeQName)
                    .isTrue();

            // The hoisted body executes and returns exactly the modeled constant.
            Object result = produced.getClass().getMethod(samMethodName).invoke(produced);
            assertThat(result)
                    .as("the hoisted %s() body returns the modeled constant", samMethodName)
                    .isEqualTo(expectedValue);
        }
    }

    // --- Fixture helpers (mirror KekropEngineRelocateBodyToHelperWriteBackTest)
    // --------------------------

    /**
     * Returns the single {@code <outerSimple>$*.class} file written under {@code pkgDir} — the synthesized
     * nested satellite — asserting exactly one exists (no more, no fewer). The copied fixture {@code T} and
     * the outer class itself do not match the {@code $}-nested pattern.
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
