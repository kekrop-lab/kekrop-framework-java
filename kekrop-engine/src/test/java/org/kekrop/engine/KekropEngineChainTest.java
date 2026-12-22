package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import org.kekrop.engine.chain.AppendAHandler;
import org.kekrop.engine.chain.AppendBHandler;
import org.kekrop.engine.chain.CyclicAHandler;
import org.kekrop.engine.chain.DualMarked;
import org.kekrop.engine.chain.DuplicateAHandler;
import org.kekrop.engine.chain.SingleMarked;
import org.kekrop.engine.nail.PlainTarget;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The execution oracle for {@link KekropEngine#run(EngineInput)} once the single-match
 * {@code findHandler} is replaced by the ordered {@code HandlerChain}.
 * <p>
 * It pins the three behaviours the chain introduces:
 * <ul>
 *   <li><b>Ordered multi-match.</b> A class carrying two handled annotations gets <b>both</b> handlers,
 *       run against one shared context in chain order. With {@link AppendBHandler} declaring
 *       {@code after(}{@code OrderZ}{@code )}, the regenerated class carries {@code markZ} before
 *       {@code markB}, and both methods execute as built — ordering is read off the accumulated
 *       output, not off a later handler reading an earlier one's edit (not supported). The fixture
 *       names are chosen so this {@code after()} order is the <b>reverse</b> of both the FQN tie-break
 *       and the alphabetical method order, so the assertion fails if the engine self-sorts instead of
 *       following the chain.</li>
 *   <li><b>Fail-fast before any I/O.</b> The chain is built once at the start of {@code run}, so a
 *       duplicate {@code handles()} or an {@code after()} cycle aborts with an {@link EngineException}
 *       <b>before any class file is read or written</b> — the staged class stays byte-for-byte
 *       untouched.</li>
 *   <li><b>Per-class selection is preserved.</b> A class carrying only one of the loaded handlers'
 *       annotations gets only that handler's effect; a class carrying none is left untouched.</li>
 * </ul>
 * Each scenario supplies the engine an <b>isolated</b> handler set through a custom class loader (see
 * {@link IsolatingServiceClassLoader}) so the real test-classpath registrations (e.g. the nail
 * handler) never leak into — or collide with — the chain under test.
 */
@DisplayName("KekropEngine.run drives the ordered HandlerChain (multi-match, fail-fast)")
class KekropEngineChainTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // --- Ordered multi-match: the headline execution oracle
    // -----------------------------------------

    // Pins ENGINE-RUN-4.
    @Test
    @DisplayName(
            "a class with two handled annotations gets both handler methods, in chain order, both executing")
    void multiMatchAppliesBothHandlersInChainOrder(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: stage the class carrying BOTH @OrderZ and @OrderB. The handler set is listed in
        // REVERSED discovery order (B before A) to prove the chain order comes from after(), not
        // from
        // ServiceLoader / file order. The fixture names also make the after() order (markZ then
        // markB)
        // diverge from the FQN tie-break and the alphabetical method order, so this is a true
        // oracle.
        Path classFile = copyCompiledClassInto(classesDir, DualMarked.class);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir, AppendBHandler.class.getName(), AppendAHandler.class.getName());

        // Act: run the whole engine pass with that isolated, ordered chain.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert #1 (execution oracle): reload the regenerated class, instantiate it, and invoke
        // BOTH
        // added methods — each must return its handler's constant, proving both effects
        // round-tripped.
        Object instance =
                freshlyLoad(classesDir, DualMarked.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Method markZ = instance.getClass().getDeclaredMethod(AppendAHandler.METHOD_NAME);
        Method markB = instance.getClass().getDeclaredMethod(AppendBHandler.METHOD_NAME);
        assertThat(markZ.invoke(instance)).isEqualTo(AppendAHandler.VALUE);
        assertThat(markB.invoke(instance)).isEqualTo(AppendBHandler.VALUE);

        // Assert #2 (order oracle): the accumulated output carries markZ before markB — both edits
        // landed on one builder in chain order. Read off the regenerated structure,
        // deterministically.
        assertThat(declaredMethodNames(classFile))
                .containsSubsequence(AppendAHandler.METHOD_NAME, AppendBHandler.METHOD_NAME);
    }

    // --- Fail-fast: the chain is validated once, before any class file is touched
    // --------------------

    // Pins ENGINE-RUN-3.
    // Pins ENGINE-CHAIN-4
    @Test
    @DisplayName("a duplicate handles() aborts the run before any class file is read or written")
    void duplicateHandlerAbortsBeforeTouchingAnyClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: two handlers claim @OrderZ. Stage a class and snapshot its bytes.
        Path classFile = copyCompiledClassInto(classesDir, DualMarked.class);
        byte[] before = Files.readAllBytes(classFile);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir,
                        AppendAHandler.class.getName(),
                        DuplicateAHandler.class.getName());

        // Act + Assert: the run aborts at chain construction with a clear duplicate diagnostic.
        assertThatThrownBy(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("Duplicate handler");

        // Assert (fail-fast): the staged class was never rewritten — bytes are byte-for-byte
        // identical.
        assertThat(Files.readAllBytes(classFile)).isEqualTo(before);
    }

    // Pins ENGINE-RUN-3.
    // Pins ENGINE-CHAIN-5
    @Test
    @DisplayName("an after() cycle aborts the run before any class file is read or written")
    void cyclicHandlersAbortBeforeTouchingAnyClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: Z is after(B) and B is after(Z) -> a 2-cycle. Stage a class and snapshot its
        // bytes.
        Path classFile = copyCompiledClassInto(classesDir, DualMarked.class);
        byte[] before = Files.readAllBytes(classFile);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir, CyclicAHandler.class.getName(), AppendBHandler.class.getName());

        // Act + Assert: the run aborts at chain construction with a clear cycle diagnostic.
        assertThatThrownBy(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining("Cycle");

        // Assert (fail-fast): the staged class was never rewritten — bytes are byte-for-byte
        // identical.
        assertThat(Files.readAllBytes(classFile)).isEqualTo(before);
    }

    // --- Per-class selection survives the move to the chain
    // -----------------------------------------

    // Pins ENGINE-RUN-4.
    @Test
    @DisplayName("a class matching only one loaded handler gets only that handler's method")
    void singleMatchAppliesOnlyTheMatchingHandler(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: both handlers loaded, but the class carries only @OrderZ.
        Path classFile = copyCompiledClassInto(classesDir, SingleMarked.class);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir, AppendAHandler.class.getName(), AppendBHandler.class.getName());

        // Act.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: markZ landed and executes; markB (the unmatched handler) is absent.
        Object instance =
                freshlyLoad(classesDir, SingleMarked.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Method markZ = instance.getClass().getDeclaredMethod(AppendAHandler.METHOD_NAME);
        assertThat(markZ.invoke(instance)).isEqualTo(AppendAHandler.VALUE);
        assertThat(declaredMethodNames(classFile))
                .contains(AppendAHandler.METHOD_NAME)
                .doesNotContain(AppendBHandler.METHOD_NAME);
    }

    // Pins ENGINE-RUN-5.
    @Test
    @DisplayName(
            "a class matching no loaded handler is left byte-for-byte unchanged under the chain")
    void noMatchLeavesClassUntouched(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: handlers loaded, but the class carries neither @OrderZ nor @OrderB.
        Path classFile = copyCompiledClassInto(classesDir, PlainTarget.class);
        byte[] before = Files.readAllBytes(classFile);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir, AppendAHandler.class.getName(), AppendBHandler.class.getName());

        // Act.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (change-tracking guard): no builder was ever requested for it, so it is not
        // rewritten.
        assertThat(Files.readAllBytes(classFile)).isEqualTo(before);
    }

    // --- Fixture helpers
    // ----------------------------------------------------------------------------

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
     * declaration order. This is the deterministic order oracle: the regenerated class's method list is
     * the accumulated output of the chain, so its order reflects the order the handlers ran in.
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
     * Loads {@code binaryName} from {@code classesDir} through a fresh loader whose parent is the
     * platform loader, so the (possibly modified) class is taken from disk rather than delegated to the
     * original copy on the test classpath.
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
