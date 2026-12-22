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
import org.kekrop.engine.e4.read.AccumulatedReadTarget;
import org.kekrop.engine.e4.read.ObserveAlphaHandler;
import org.kekrop.engine.e4.read.ReadAccumulatedHandler;
import org.kekrop.engine.e4.read.ReadAfterTarget;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The execution oracle for {@link Context#currentClass()}: once a builder already exists for the
 * current entry, {@code currentClass()} must return the <b>accumulated</b> state (reflecting an earlier
 * handler's {@code editClass()} additions on the SAME class), while a read still never marks the class
 * changed (only actually calling a mutator on the builder {@code editClass()} returns does —
 * {@code editClass()} itself no longer does).
 * <p>
 * Both oracles run a "B-after-A on ONE class" scenario: a single annotated class matched by two handlers
 * where the second declares {@code after()} the first, so the chain runs A then B against the same shared
 * {@code Context} cursor.
 * <ul>
 *   <li><b>Accumulated read is observable.</b> {@link AccumulatedReadTarget} carries {@code @FeatureA} and
 *       {@code @FeatureSawAlpha}. {@link AddAlphaHandler} adds {@code alpha()}; {@link ObserveAlphaHandler}
 *       (ordered {@code after(FeatureA)}) then reads {@code currentClass()} and adds {@code sawAlpha()}
 *       <b>only if</b> it observes {@code alpha()}. The regenerated class must carry {@code sawAlpha()} and
 *       it must execute — proving B saw A's accumulated edit. Against the earlier code
 *       {@code currentClass()} returns the original model (no {@code alpha()} visible) so {@code sawAlpha()}
 *       is absent &rarr; the assertion fails.</li>
 *   <li><b>An accumulated read does not mark the class changed.</b> {@link ReadAfterTarget} carries
 *       {@code @FeatureA} and {@code @FeatureReadAfter}. {@link AddAlphaHandler} adds {@code alpha()};
 *       {@link ReadAccumulatedHandler} (ordered after it) only reads {@code currentClass()} and never edits.
 *       The regenerated class must carry exactly {@code alpha()} — the read contributed nothing — confirming
 *       that observing the accumulated model is not itself a change.</li>
 * </ul>
 * Each scenario supplies the engine an <b>isolated</b> handler set through a custom class loader
 * (see {@link IsolatingServiceClassLoader}, the same idiom as {@code KekropEngineRunScopedWorldTest}) so the
 * real test-classpath registrations never leak into the chain under test.
 */
@DisplayName(
        "Context.currentClass() reflects an earlier handler's accumulated edits on the same class")
class KekropEngineAccumulatedReadTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // --- (1) B, ordered after A, sees A's accumulated edit through currentClass()
    // --------------------

    // Pins ENGINE-TRACKING-4.
    // Pins FRAMEWORK-ORDERING-12
    @Test
    @DisplayName(
            "a later handler observes an earlier handler's added method via currentClass() and reacts to it")
    void laterHandlerObservesEarlierEditViaCurrentClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: ONE class carrying both annotations; A (adds alpha()) and B (after A) loaded
        // together.
        // B adds sawAlpha() ONLY IF currentClass() shows it A's alpha() — so its presence proves
        // the read
        // reflected the accumulated edit.
        Path targetFile = copyCompiledClassInto(classesDir, AccumulatedReadTarget.class);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir,
                        AddAlphaHandler.class.getName(),
                        ObserveAlphaHandler.class.getName());

        // Act: one pass; A runs first, then B reads the accumulated state.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (structure): both the editing handler's method AND B's derived method are present.
        // The
        // derived sawAlpha() is the load-bearing one — it only exists if B observed alpha() via
        // currentClass().
        assertThat(declaredMethodNames(targetFile))
                .contains(AddAlphaHandler.METHOD_NAME, ObserveAlphaHandler.METHOD_NAME);

        // Assert (execution oracle): reload and invoke sawAlpha() — proving B's derived method
        // round-tripped
        // and that B genuinely saw A's edit (it would have added nothing had currentClass() been
        // the original).
        Object target =
                freshlyLoad(classesDir, AccumulatedReadTarget.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Method sawAlpha = target.getClass().getDeclaredMethod(ObserveAlphaHandler.METHOD_NAME);
        assertThat(sawAlpha.invoke(target)).isEqualTo(ObserveAlphaHandler.VALUE);
    }

    // --- (2) reading the accumulated state must not, by itself, mark the class changed
    // ---------------

    // Pins ENGINE-TRACKING-5.
    @Test
    @DisplayName("a handler that only reads the accumulated currentClass() adds nothing of its own")
    void readingAccumulatedStateDoesNotAddToTheClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: ONE class carrying both annotations; A (adds alpha()) and a pure-reader B (after
        // A) that
        // reads the accumulated currentClass() but never calls editClass().
        Path targetFile = copyCompiledClassInto(classesDir, ReadAfterTarget.class);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir,
                        AddAlphaHandler.class.getName(),
                        ReadAccumulatedHandler.class.getName());

        // Act.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: the regenerated class carries EXACTLY alpha() — A's edit — and nothing the read
        // added.
        // Observing the accumulated model is not itself a change.
        assertThat(declaredMethodNames(targetFile)).containsExactly(AddAlphaHandler.METHOD_NAME);
    }

    // --- Fixture helpers (mirror KekropEngineRunScopedWorldTest)
    // -------------------------------------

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
