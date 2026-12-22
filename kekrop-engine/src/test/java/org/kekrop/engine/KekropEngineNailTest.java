package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.engine.nail.NailHandler;
import org.kekrop.engine.nail.NailTarget;
import org.kekrop.engine.nail.PlainTarget;

/**
 * The end-to-end nail: the execution oracle for {@link KekropEngine#run(EngineInput)}.
 * <p>
 * This is the risky integration of the engine — the full pipe in one pass over a real {@code .class}
 * folder: <b>discover</b> handlers via {@code ServiceLoader} → <b>read</b> each class through
 * {@code kekrop-bytecode} → <b>match</b> a handler by annotation name → hand it a {@link Context} → the handler
 * <b>edits</b> via a model builder → <b>write</b> the changed class back (opaque constructor body copied
 * verbatim, generated method lowered from model AST). The oracle is <b>execution</b>: reload the
 * regenerated class with a fresh loader, instantiate it, invoke the freshly added method, and assert the
 * handler's change took effect. {@code BytecodeAssertions} validity is already guaranteed inside
 * {@code BytecodeMapper.write}, so a loadable class is the proof the structural edit round-tripped.
 * <p>
 * {@link NailHandler} (owns {@code @NailMarked}, adds {@code int kekropAnswer()} returning {@code 42}) is
 * registered on the test classpath via {@code META-INF/services/org.kekrop.engine.Handler}; the engine's
 * input class loader is the test classpath loader, where that handler lives.
 */
@DisplayName("KekropEngine.run drives the whole discover→read→handle→write→reload pipe")
class KekropEngineNailTest {

    // --- EngineInput value contract (Bucket-A: fail-fast nullability)
    // --------------------------------

    @Test
    @DisplayName("EngineInput rejects a null classesDir")
    // Intentional null argument: this test verifies the fail-fast guard rejects it.
    // Pins ENGINE-RUN-10.
    @SuppressWarnings("DataFlowIssue")
    void engineInputRejectsNullClassesDir() {
        assertThatThrownBy(() -> new EngineInput(null, getClass().getClassLoader()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("classesDir");
    }

    @Test
    @DisplayName("EngineInput rejects a null classLoader")
    // Intentional null argument: this test verifies the fail-fast guard rejects it.
    // Pins ENGINE-RUN-10.
    @SuppressWarnings("DataFlowIssue")
    void engineInputRejectsNullClassLoader(@TempDir Path classesDir) {
        assertThatThrownBy(() -> new EngineInput(classesDir, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("classLoader");
    }

    // Pins ENGINE-RUN-10.
    @Test
    @DisplayName("EngineInput exposes exactly the values it was constructed with")
    void engineInputExposesItsValues(@TempDir Path classesDir) {
        ClassLoader loader = getClass().getClassLoader();

        EngineInput input = new EngineInput(classesDir, loader);

        assertThat(input.classesDir()).isEqualTo(classesDir);
        assertThat(input.classLoader()).isSameAs(loader);
    }

    // --- The end-to-end execution oracle
    // ------------------------------------------------------------

    // Pins ENGINE-RUN-5.
    @Test
    @DisplayName(
            "an annotated class is regenerated with the handler's method, which executes as built")
    void annotatedClassGainsExecutableHandlerMethod(@TempDir Path classesDir) throws Exception {
        // Arrange: a single annotated class in the compiled-output folder; its handler is on the
        // classpath. The class has the implicit constructor (a real opaque body) to exercise the
        // write(model, originalBytes) opaque-copy path.
        copyCompiledClassInto(classesDir, NailTarget.class);

        // Act: run the whole engine pass over the folder.
        new KekropEngine().run(new EngineInput(classesDir, getClass().getClassLoader()));

        // Assert (execution oracle): reload the regenerated class in isolation, instantiate it, and
        // invoke the method the handler added — it must return the handler's constant.
        Object instance =
                freshlyLoad(classesDir, NailTarget.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Method added = instance.getClass().getDeclaredMethod(NailHandler.METHOD_NAME);

        assertThat(added.invoke(instance)).isEqualTo(NailHandler.ANSWER);
    }

    // Pins ENGINE-RUN-5.
    // Pins FRAMEWORK-TRACKING-6
    @Test
    @DisplayName(
            "a class with no handled annotation is left byte-for-byte unchanged (write only what changed)")
    void unannotatedClassIsLeftUntouched(@TempDir Path classesDir) throws Exception {
        // Arrange: a class no loaded handler matches.
        Path classFile = copyCompiledClassInto(classesDir, PlainTarget.class);
        byte[] before = Files.readAllBytes(classFile);

        // Act: run the engine over the folder.
        new KekropEngine().run(new EngineInput(classesDir, getClass().getClassLoader()));

        // Assert (Bucket-A change-tracking guard): no builder was ever requested for it, so it is
        // not
        // "changed" and must not be rewritten — the bytes on disk are identical.
        assertThat(Files.readAllBytes(classFile)).isEqualTo(before);
    }

    // --- Fixture helpers
    // ----------------------------------------------------------------------------

    /**
     * Copies the already-compiled {@code .class} of {@code type} from the test classpath into
     * {@code classesDir}, preserving its package path, and returns the written file. This stages a real
     * compiled class into the engine's input folder without invoking the compiler at runtime.
     */
    private Path copyCompiledClassInto(Path classesDir, Class<?> type) throws Exception {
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
    private Class<?> freshlyLoad(Path classesDir, String binaryName) throws Exception {
        URL[] urls = {classesDir.toUri().toURL()};
        try (URLClassLoader loader =
                new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            return Class.forName(binaryName, true, loader);
        }
    }
}
