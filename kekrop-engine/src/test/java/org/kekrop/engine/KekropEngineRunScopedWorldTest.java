package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.e4.AddAlphaHandler;
import org.kekrop.engine.e4.AddBetaHandler;
import org.kekrop.engine.e4.DualEdited;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.e4.EditedBeta;
import org.kekrop.engine.e4.ReadOnlyHandler;
import org.kekrop.engine.e4.ReadOnlyTarget;
import org.kekrop.engine.e4.RequestWithoutMutatingHandler;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The execution oracle for {@link KekropEngine#run(EngineInput)} once the per-class {@code ClassWorld}
 * becomes a single <b>run-scoped</b> world that registers every selected class as an entry, accumulates
 * the changed ones, and writes each changed class back exactly once <b>after the whole pass</b>.
 * <p>
 * Because the run-scoped world has <b>no cross-class read</b> here, the externally observable final file contents
 * are identical whether the engine writes per-class or write-once-at-end. So these oracles pin the
 * <i>correctness of the run-scoped accumulation</i>, not write timing:
 * <ul>
 *   <li><b>Two classes both edited in one run.</b> {@link EditedAlpha} (gains {@code alpha()}) and
 *       {@link EditedBeta} (gains {@code beta()}) are processed in the same run; <b>both</b> files are
 *       rewritten correctly and both added methods execute as built. The run-scoped map must therefore
 *       hold and write back more than one changed entry — a per-class world that forgot the previous class
 *       would still pass each in isolation, but here both are asserted to round-trip in one run.</li>
 *   <li><b>A selected-but-untouched class is never rewritten.</b> {@link ReadOnlyTarget} matches
 *       {@link ReadOnlyHandler}, which only reads (never {@code editClass()}). Run together with an edited
 *       class, its file must stay <b>byte-for-byte identical</b> — proving the engine writes back only the
 *       changed entries even when the run as a whole did change other entries.</li>
 *   <li><b>Within-class accumulation is preserved.</b> {@link DualEdited} carries both feature
 *       annotations, so both handlers run against one shared builder and the regenerated class carries
 *       <b>both</b> {@code alpha()} and {@code beta()} — the run-scoped refactor must keep one shared
 *       builder per class, not spin up a fresh one per handler.</li>
 * </ul>
 * Each scenario supplies the engine an <b>isolated</b> handler set through a custom class loader
 * (see {@link IsolatingServiceClassLoader}, the same idiom as {@code KekropEngineChainTest}) so the real
 * test-classpath registrations never leak into the chain under test. The suite covers the
 * run-scoped {@code ClassWorld} and the write-once-at-end pass.
 */
@DisplayName(
        "KekropEngine.run accumulates a run-scoped ClassWorld and writes back every changed class")
class KekropEngineRunScopedWorldTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // --- (1) two classes both edited in one run -> BOTH files rewritten correctly
    // --------------------

    // Pins ENGINE-RUN-6.
    // Pins FRAMEWORK-TRACKING-3
    @Test
    @DisplayName("two classes edited by different handlers in one run are both rewritten correctly")
    void twoEditedClassesInOneRunAreBothRewritten(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage TWO distinct annotated classes, each matched by a DIFFERENT editing
        // handler, and
        // load both handlers in one isolated chain. One engine run must process both and write both
        // back.
        Path alphaFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        Path betaFile = copyCompiledClassInto(classesDir, EditedBeta.class);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir,
                        AddAlphaHandler.class.getName(),
                        AddBetaHandler.class.getName());

        // Act: one pass over the folder.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (structure): each regenerated class carries exactly its handler's added method.
        assertThat(declaredMethodNames(alphaFile))
                .contains(AddAlphaHandler.METHOD_NAME)
                .doesNotContain(AddBetaHandler.METHOD_NAME);
        assertThat(declaredMethodNames(betaFile))
                .contains(AddBetaHandler.METHOD_NAME)
                .doesNotContain(AddAlphaHandler.METHOD_NAME);

        // Assert (execution oracle): reload BOTH regenerated classes and invoke each added method —
        // both
        // round-tripped from the run-scoped map, so the map held two changed entries and wrote both
        // back.
        Object alpha =
                freshlyLoad(classesDir, EditedAlpha.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Object beta =
                freshlyLoad(classesDir, EditedBeta.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Method alphaMethod = alpha.getClass().getDeclaredMethod(AddAlphaHandler.METHOD_NAME);
        Method betaMethod = beta.getClass().getDeclaredMethod(AddBetaHandler.METHOD_NAME);
        assertThat(alphaMethod.invoke(alpha)).isEqualTo(AddAlphaHandler.VALUE);
        assertThat(betaMethod.invoke(beta)).isEqualTo(AddBetaHandler.VALUE);
    }

    // --- (2) a selected-but-untouched class is never rewritten, even alongside a changed one
    // ---------

    // Pins ENGINE-RUN-6, ENGINE-TRACKING-2.
    // Pins FRAMEWORK-TRACKING-6
    @Test
    @DisplayName(
            "a selected-but-read-only class stays byte-for-byte unchanged while another class is rewritten")
    void selectedButReadOnlyClassIsNeverRewritten(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage an EDITED class and a SELECTED-BUT-READ-ONLY class, and load both their
        // handlers.
        // The read-only handler matches but never calls editClass(), so its class is selected yet
        // unchanged.
        Path editedFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        Path readOnlyFile = copyCompiledClassInto(classesDir, ReadOnlyTarget.class);
        byte[] readOnlyBefore = Files.readAllBytes(readOnlyFile);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir,
                        AddAlphaHandler.class.getName(),
                        ReadOnlyHandler.class.getName());

        // Act: one pass; the run as a whole DOES change a class (EditedAlpha), exercising
        // write-back.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (the edited class was indeed rewritten — proves the run is not a global no-op) ...
        assertThat(declaredMethodNames(editedFile)).contains(AddAlphaHandler.METHOD_NAME);
        // ... while the selected-but-untouched class is byte-for-byte identical: no builder was
        // ever
        // requested for its run-scoped entry, so it is not among the changed entries written back.
        assertThat(Files.readAllBytes(readOnlyFile)).isEqualTo(readOnlyBefore);
    }

    // --- (2b) requesting a builder without mutating it leaves the file untouched --------

    // Pins FRAMEWORK-TRACKING-2
    @Test
    @DisplayName(
            "a handler that calls editClass() but never a mutator leaves the class file byte-for-byte unchanged")
    void editClassWithoutMutatingLeavesTheFileUnchanged(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: a selected class whose handler requests the builder and walks away.
        Path targetFile = copyCompiledClassInto(classesDir, ReadOnlyTarget.class);
        byte[] before = Files.readAllBytes(targetFile);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, RequestWithoutMutatingHandler.class.getName());

        // Act
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: requesting the builder alone is not a change, so nothing was rewritten.
        assertThat(Files.readAllBytes(targetFile)).isEqualTo(before);
    }

    // --- (3) within-class accumulation on one shared builder is preserved ---------------------

    // Pins ENGINE-TRACKING-3.
    // Pins FRAMEWORK-ORDERING-12
    @Test
    @DisplayName("two handlers on one class accumulate onto one shared builder (both edits land)")
    void twoHandlersOnOneClassAccumulateOnOneSharedBuilder(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: a single class carrying BOTH feature annotations, with both editing handlers
        // loaded.
        Path dualFile = copyCompiledClassInto(classesDir, DualEdited.class);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir,
                        AddAlphaHandler.class.getName(),
                        AddBetaHandler.class.getName());

        // Act.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: the regenerated class carries BOTH added methods — the edits stacked on one
        // builder, not
        // a fresh-builder-per-handler. Both also execute, proving each method body round-tripped.
        assertThat(declaredMethodNames(dualFile))
                .contains(AddAlphaHandler.METHOD_NAME, AddBetaHandler.METHOD_NAME);
        Object dual =
                freshlyLoad(classesDir, DualEdited.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Method alphaMethod = dual.getClass().getDeclaredMethod(AddAlphaHandler.METHOD_NAME);
        Method betaMethod = dual.getClass().getDeclaredMethod(AddBetaHandler.METHOD_NAME);
        assertThat(alphaMethod.invoke(dual)).isEqualTo(AddAlphaHandler.VALUE);
        assertThat(betaMethod.invoke(dual)).isEqualTo(AddBetaHandler.VALUE);
    }

    // --- Fixture helpers (mirrors KekropEngineChainTest)
    // ---------------------------------------------

    /**
     * Builds a class loader that exposes <b>exactly</b> the given handler FQNs to {@code ServiceLoader}
     * and nothing else, writing a one-provider-per-line service file into {@code serviceDir}.
     */
    @NotNull
    private ClassLoader isolatedHandlers(@NotNull Path serviceDir, @NotNull String... handlerFqns)
            throws IOException {
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handlerFqns));
        return new IsolatingServiceClassLoader(
                getClass().getClassLoader(), HANDLER_SERVICE, serviceFile.toUri().toURL());
    }

    /**
     * Reads {@code classFile} back through {@code kekrop-bytecode} and returns its declared-method names in
     * declaration order.
     */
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

    /**
     * Copies the already-compiled {@code .class} of {@code type} from the test classpath into
     * {@code classesDir}, preserving its package path, and returns the written file.
     */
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
     * loader, so the (possibly modified) class is taken from disk rather than delegated to the original
     * copy on the test classpath.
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
     * otherwise delegates. Class loading itself delegates to the parent (standard delegation), so the
     * listed handler classes resolve against the real test classpath and share the engine's
     * {@link Handler} type; only the {@code META-INF/services} lookup is overridden, isolating each
     * scenario's handler set from the registrations on the shared test classpath.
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
