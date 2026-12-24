package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.engine.relocate.RelocateBodyToHelperHandler;
import org.kekrop.engine.relocate.RelocateCollisionHandler;
import org.kekrop.engine.relocate.RelocateCollisionTarget;
import org.kekrop.engine.relocate.RelocateInterfaceTarget;
import org.kekrop.engine.relocate.RelocateNonPlainHandler;
import org.kekrop.engine.relocate.RelocateRefusedShapes;
import org.kekrop.engine.relocate.RelocateSoleMethodHandler;
import org.kekrop.engine.relocate.RelocateTarget;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The <b>relocate-body-to-helper write-back</b> tests: the engine gives a handler a
 * first-class way to relocate an opaque method body into a renamed helper — via the new
 * {@link Context#relocateBodyToHelper(KekropPlainMethod, String)} operation — and carries the resulting
 * per-class remap through to the {@code kekrop-bytecode} write side (the {@code opaqueSourceRemap} overload,
 *). This is the delegation-not-body-edit mechanism the method-body-opacity invariant prescribes
 * (BYTECODE-OPACITY-2): the existing body is moved as one verbatim unit into {@code m$original} and a freshly
 * generated {@code m} wrapper (built as model AST) calls it.
 * <p>
 * <b>Four scenarios:</b>
 * <ol>
 *   <li><b>End-to-end oracle</b> — relocate {@code m}'s opaque body into {@code m$original}, add a
 *       generated {@code m} wrapper delegating to it plus a constant; after write-back the class is
 *       {@code BytecodeAssertions}-valid, loads via a custom loader, and {@code m()} runs the original
 *       behaviour <em>plus</em> the wrapper's addition.</li>
 *   <li><b>Collision guard</b> — relocating into a {@code helperName + descriptor} that already exists
 *       fails fast with a clear diagnostic (no silent overwrite/shadow).</li>
 *   <li><b>Type-variable refusal</b> — relocating a method with a parameter or return type that is a
 *       type variable or an array of one is refused, with a message that says what is refused and what to
 *       do about it.</li>
 *   <li><b>Plain-classes-only v1 caveat</b> — relocating on a non-plain kind (an interface, whose methods
 *       are {@code KekropPlainMethod} too) is rejected fail-fast with a clear {@code EngineException} rather
 *       than a raw {@code ClassCastException}, since the bytecode write side carries a verbatim opaque body for
 *       a plain class only.</li>
 * </ol>
 * <p>
 * <b>API surface.</b> Every scenario handler is written against {@code Context.relocateBodyToHelper}; the
 * suite covers the operation, the per-class remap table, and the write-back wiring into the remap overload.
 */
@DisplayName(
        "Context.relocateBodyToHelper relocates an opaque body into a renamed helper and remaps write-back")
class KekropEngineRelocateBodyToHelperWriteBackTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-RELOCATION-2.
    // Pins FRAMEWORK-OPACITY-5
    @Test
    @DisplayName(
            "relocate + generated wrapper: m() returns the original behaviour plus the wrapper's addition")
    void relocateThenWrapDuringRunRoundTripsToExecutableBytecode(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage the handled target (its m() carries a real opaque body returning
        // ORIGINAL_VALUE).
        Path targetFile = copyCompiledClassInto(classesDir, RelocateTarget.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, RelocateBodyToHelperHandler.class.getName());

        // Act: one pass. The handler relocates m's opaque body into m$original and adds the m
        // wrapper.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (structure): the regenerated class declares BOTH the wrapper m and the relocated
        // helper.
        assertThat(declaredMethodNames(targetFile))
                .contains(
                        RelocateBodyToHelperHandler.METHOD_NAME,
                        RelocateBodyToHelperHandler.HELPER_NAME);

        // Assert (verifier gate): the regenerated bytecode passes an explicit ClassFile.verify
        // check
        // (the mandatory generated-bytecode gate, AGENTS.md Part 2 §1).
        BytecodeAssertions.assertValid(Files.readAllBytes(targetFile));

        // Assert (execution oracle): reload and invoke m(). It delegates to the relocated opaque
        // body
        // (returning ORIGINAL_VALUE) and adds WRAPPER_DELTA, so the exact sum proves both the
        // verbatim
        // relocation and the wrapper's addition round-tripped to executable bytecode.
        Class<?> reloaded = freshlyLoad(classesDir, RelocateTarget.class.getName());
        Object instance = reloaded.getDeclaredConstructor().newInstance();
        Method m = reloaded.getDeclaredMethod(RelocateBodyToHelperHandler.METHOD_NAME);
        assertThat(m.invoke(instance))
                .isEqualTo(
                        RelocateTarget.ORIGINAL_VALUE + RelocateBodyToHelperHandler.WRAPPER_DELTA);
    }

    // Pins ENGINE-RELOCATION-3.
    // Pins FRAMEWORK-OPACITY-6
    @Test
    @DisplayName("collision guard: relocating onto an existing helper name + descriptor fails fast")
    void relocateOntoExistingHelperNameFailsFast(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: the target already declares both m() and m$original() with the same ()I
        // descriptor.
        copyCompiledClassInto(classesDir, RelocateCollisionTarget.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, RelocateCollisionHandler.class.getName());

        // Act: the run drives the handler, which asks to relocate m onto the taken helper key.
        Throwable thrown =
                catchThrowable(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)));

        // Assert: it fails fast (unchecked build-time failure) with a diagnostic naming the
        // colliding key —
        // no silent overwrite or shadow of the pre-existing method.
        assertThat(thrown)
                .as("relocating onto an existing helper name must fail fast")
                .isInstanceOf(RuntimeException.class);
        assertThat(causeChainText(thrown))
                .as("the collision diagnostic must name the colliding helper")
                .contains(RelocateCollisionHandler.HELPER_NAME);
    }

    // Pins ENGINE-RELOCATION-4.
    // Pins FRAMEWORK-OPACITY-6
    @TestFactory
    @DisplayName("a parameter or return type that is a type variable or an array of one is refused")
    Stream<DynamicTest> relocateTypeVariableTypedMethodIsRefused() {
        return Stream.of(
                        RelocateRefusedShapes.ClassScalarIn.class,
                        RelocateRefusedShapes.ClassArrayIn.class,
                        RelocateRefusedShapes.ClassScalarOut.class,
                        RelocateRefusedShapes.ClassArrayOut.class,
                        RelocateRefusedShapes.MethodScalarIn.class,
                        RelocateRefusedShapes.MethodArrayIn.class,
                        RelocateRefusedShapes.MethodScalarOut.class,
                        RelocateRefusedShapes.MethodArrayOut.class)
                .map(shape ->
                        DynamicTest.dynamicTest(
                                shape.getSimpleName() + " is refused and left unwritten",
                                () -> assertRefusedAndUntouched(shape)));
    }

    // Pins ENGINE-RELOCATION-4.
    @Test
    @DisplayName("the refusal names the class and the method")
    void refusalNamesClassAndMethod() throws Exception {
        String message = refusalMessage(RelocateRefusedShapes.ClassScalarIn.class);

        assertThat(message)
                .contains(RelocateRefusedShapes.ClassScalarIn.class.getName())
                .containsPattern("\\bstore\\b");
    }

    // Pins ENGINE-RELOCATION-4.
    @TestFactory
    @DisplayName(
            "the refusal of a parameter names it by its ordinal from one, never by a model name")
    Stream<DynamicTest> refusalNamesTheOffendingParameter() {
        return Stream.of(
                        RelocateRefusedShapes.ClassScalarIn.class,
                        RelocateRefusedShapes.ClassArrayIn.class)
                .map(shape ->
                        DynamicTest.dynamicTest(
                                shape.getSimpleName() + " names parameter 2",
                                () ->
                                        assertThat(refusalMessage(shape))
                                                .containsPattern("\\bparameter 2\\b")
                                                .doesNotContainPattern("\\bparameter 1\\b")
                                                .doesNotContainPattern("\\barg\\d")));
    }

    // Pins ENGINE-RELOCATION-4.
    @Test
    @DisplayName("the refusal of a return type names that return type")
    void refusalNamesTheOffendingReturnType() throws Exception {
        String message = refusalMessage(RelocateRefusedShapes.MethodScalarOut.class);

        assertThat(message)
                .containsPattern("(?i)return[^.;]{0,60}\\bAnswer\\b|\\bAnswer\\b[^.;]{0,60}return");
    }

    // Pins ENGINE-RELOCATION-4.
    @Test
    @DisplayName("the refusal says that a type variable or an array of one is what is refused")
    void refusalSaysWhatShapeIsRefused() throws Exception {
        String message = refusalMessage(RelocateRefusedShapes.ClassScalarIn.class);

        assertThat(message).containsIgnoringCase("type variable").containsIgnoringCase("array");
    }

    // Pins ENGINE-RELOCATION-4.
    @Test
    @DisplayName("the refusal says that a type variable inside type arguments is fine")
    void refusalSaysTypeArgumentsAreFine() throws Exception {
        String message = refusalMessage(RelocateRefusedShapes.ClassScalarIn.class);

        assertThat(message.split("(?<=[.;])\\s"))
                .anySatisfy(sentence ->
                        assertThat(sentence)
                                .containsPattern("(?i)\\b(type|generic) arguments?\\b")
                                .containsPattern(
                                        "(?i)\\b(fine|accept\\w*|allow\\w*|support\\w*"
                                                + "|permit\\w*|wrapped|ok)\\b"));
    }

    // Pins ENGINE-RELOCATION-4.
    @Test
    @DisplayName("the refusal says to use a type that is not a type variable")
    void refusalSuggestsAnotherType() throws Exception {
        String message = refusalMessage(RelocateRefusedShapes.ClassScalarIn.class);

        assertThat(message)
                .containsPattern(
                        "(?i)not (a |itself a )?type variable|other than a type variable"
                                + "|concrete type|non-generic type|specific type");
    }

    // Pins ENGINE-RELOCATION-4.
    @Test
    @DisplayName("the refusal says how to leave the method unwrapped")
    void refusalSuggestsLeavingTheMethodUnwrapped() throws Exception {
        String message = refusalMessage(RelocateRefusedShapes.ClassScalarIn.class);

        assertThat(message).containsPattern("(?i)\\b(remov|drop|delet)\\w*");
    }

    // Pins ENGINE-RELOCATION-4.
    @Test
    @DisplayName("the refusal uses no term of the engine's internals")
    void refusalUsesNoEngineInternalTerm() throws Exception {
        String message = refusalMessage(RelocateRefusedShapes.ClassScalarIn.class);

        assertThat(message)
                .doesNotContainIgnoringCase("remap")
                .doesNotContainIgnoringCase("descriptor")
                .doesNotContainPattern("\\bv1\\b");
    }

    // Pins ENGINE-RELOCATION-5.
    // Pins FRAMEWORK-OPACITY-6
    @Test
    @DisplayName(
            "plain-classes-only v1: relocating on a non-plain kind (interface) is rejected fail-fast, not a raw CCE")
    void relocateOnNonPlainClassKindFailsFast(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: the handled target is an interface — a KekropClass<KekropPlainMethod>, so its
        // m() is a
        // KekropPlainMethod and the relocate call is reachable, yet the bytecode write side carries
        // a verbatim
        // opaque body for a plain class only.
        copyCompiledClassInto(classesDir, RelocateInterfaceTarget.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, RelocateNonPlainHandler.class.getName());

        // Act: the run drives the handler, which asks to relocate the enum's m() body.
        Throwable thrown =
                catchThrowable(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)));

        // Assert: it fails fast (unchecked build-time failure) rather than proceeding to corrupt
        // bytecode.
        assertThat(thrown).as("the run must fail fast").isNotNull();
        assertThat(thrown)
                .as("relocating on a non-plain class kind must fail fast")
                .isInstanceOf(RuntimeException.class);
        // The failure must be the clean, diagnostic guard — NOT a raw ClassCastException from the
        // builder cast
        // (the exact latent defect this fixture pins). No throwable in the cause chain is a
        // ClassCastException.
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            assertThat(current)
                    .as("the guard must fail fast cleanly, never surface a raw ClassCastException")
                    .isNotInstanceOf(ClassCastException.class);
        }
        assertThat(causeChainText(thrown).toLowerCase())
                .as("the rejection diagnostic must point at the plain-classes-only limitation")
                .contains("plain class only");
    }

    // --- Fixture helpers (mirror KekropEngineExternalCallWriteBackTest /
    // KekropEngineNewClassWriteBackTest) ---

    private void assertRefusedAndUntouched(@NotNull Class<?> shape) throws Exception {
        Path classesDir = Files.createTempDirectory("refused-classes");
        Path classFile = copyCompiledClassInto(classesDir, shape);
        byte[] before = Files.readAllBytes(classFile);

        Throwable thrown = runRefused(classesDir);

        assertThat(thrown).isInstanceOf(EngineException.class);
        assertThat(causeChainText(thrown)).containsIgnoringCase("type variable");
        assertThat(Files.readAllBytes(classFile)).isEqualTo(before);
    }

    /** The message of the innermost {@link EngineException} a run over {@code shape} fails with. */
    @NotNull
    private String refusalMessage(@NotNull Class<?> shape) throws Exception {
        Path classesDir = Files.createTempDirectory("refused-classes");
        copyCompiledClassInto(classesDir, shape);

        Throwable thrown = runRefused(classesDir);

        assertThat(thrown).isInstanceOf(EngineException.class);
        String message = null;
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            if (current instanceof EngineException) {
                message = current.getMessage();
            }
        }
        assertThat(message).isNotNull();
        return message;
    }

    private Throwable runRefused(@NotNull Path classesDir) throws IOException {
        Path serviceDir = Files.createTempDirectory("refused-service");
        ClassLoader handlers =
                isolatedHandlers(serviceDir, RelocateSoleMethodHandler.class.getName());
        return catchThrowable(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)));
    }

    /** Flattens a throwable and its whole cause chain into one string, for robust diagnostic assertions. */
    @NotNull
    private static String causeChainText(@NotNull Throwable thrown) {
        StringBuilder text = new StringBuilder();
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            if (current.getMessage() != null) {
                text.append(current.getMessage()).append('\n');
            }
        }
        return text.toString();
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
    private static List<String> declaredMethodNames(@NotNull Path classFile) throws IOException {
        KekropPlainClass regenerated =
                (KekropPlainClass) new BytecodeMapper().read(Files.readAllBytes(classFile));
        List<String> names = new ArrayList<>();
        for (KekropPlainMethod method : regenerated.getDeclaredMethods()) {
            names.add(method.getName());
        }
        return names;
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
     * Loads {@code binaryName} from {@code classesDir} through a fresh loader whose parent is the platform
     * loader, so the regenerated class is taken from disk. The target extends {@code Object} and returns
     * {@code int}, so the platform parent suffices (no external supertypes to link).
     */
    @NotNull
    private Class<?> freshlyLoad(@NotNull Path classesDir, @NotNull String binaryName)
            throws Exception {
        URL[] urls = {classesDir.toUri().toURL()};
        try (URLClassLoader loader =
                new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            return Class.forName(binaryName, true, loader);
        }
    }

    /**
     * A class loader that serves a single caller-supplied URL for one service-registration resource and
     * otherwise delegates (class loading delegates to the parent), so the listed handler resolves against
     * the real test classpath while only the {@code META-INF/services} lookup is overridden.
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
