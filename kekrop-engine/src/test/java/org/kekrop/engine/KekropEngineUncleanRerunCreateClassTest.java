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
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.e7.NewClassHandler;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The end-to-end oracle: a SECOND {@link KekropEngine#run(EngineInput)} over the SAME
 * {@code classesDir}, with no intervening {@code clean} and no source change — the exact shape of a
 * second {@code mvn verify} in one working directory — must succeed even though the first run already
 * created a brand-new class via {@link Context#createClass(String)}.
 * <p>
 * Found by a committed engine-integration test (in {@code kekrop-database-handler}, over
 * {@code SchemaChangeLogGenerator}'s real {@code createClass} call): {@code ClassWorld.createClass}'s
 * on-disk collision guard rejects ANY pre-existing file at its derived path unconditionally, and
 * {@code kekrop-maven-plugin}'s own {@code PristineStore} never protects a from-scratch artifact —
 * it has no compiler-original bytes to restore it from. This test reproduces the identical failure shape
 * directly at the engine level, with the lighter {@link NewClassHandler}/{@link EditedAlpha} fixture
 * {@link KekropEngineNewClassWriteBackTest} already exercises for a single run, then drives a SECOND run
 * to pin the recovery ({@link GeneratedOutputManifest}): the manifest {@code ClassWorld} persists at
 * the end of a successful run lets the second run's {@code createClass} recognize its own prior output and
 * overwrite it instead of rejecting the collision.
 * <p>
 * <b>Why the manifest matters.</b> Without {@link GeneratedOutputManifest}, the second {@code run} call
 * below throws {@link EngineException} naming the companion class's on-disk collision — shown by
 * {@link #secondRunWithoutTheManifestStillCollides(Path, Path)}, which bypasses the manifest by pointing the
 * second run at a classesDir whose sibling manifest was never written (simulating a manifest read/write
 * failure).
 * <p>
 * <b>Trust boundary.</b> Recognition is by path AND content
 * hash, never path alone — {@link #aForeignFileAtAPreviouslyGeneratedPathIsStillRefused(Path, Path)}
 * proves that a foreign file later placed at a path this SAME engine once genuinely owned is still
 * refused, exactly like
 * any other unrecognized on-disk collision, rather than silently overwritten merely because its path was
 * once engine-owned.
 */
@DisplayName(
        "a second KekropEngine.run() over the same classesDir, no clean in between, does not fail on createClass's own prior output")
class KekropEngineUncleanRerunCreateClassTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "two consecutive runs over the same classesDir (no clean, no source change) both succeed; the companion class survives valid and callable")
    void secondUncleanRunSucceeds(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: stage only the handled trigger (EditedAlpha, @FeatureA) — the run creates a
        // brand-new
        // companion class from scratch via createClass, never editing EditedAlpha itself.
        Path handledFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, NewClassHandler.class.getName());
        Path generatedFile = classesDir.resolve("org/kekrop/engine/e7/Generated.class");

        // Act: first run — creates the companion class fresh.
        new KekropEngine().run(new EngineInput(classesDir, handlers));
        assertThat(Files.exists(generatedFile)).as("first run: companion class written").isTrue();

        // Act: second run, same classesDir, no clean, no source change — the exact "second mvn
        // verify in
        // the same working directory" shape. Must NOT throw.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert: the companion class still exists, still carries the generated method, and is
        // still valid,
        // executable bytecode — the second run genuinely regenerated it rather than merely leaving
        // stale
        // bytes untouched by accident.
        assertThat(Files.exists(generatedFile))
                .as("second run: companion class still present")
                .isTrue();
        assertThat(declaredMethodNames(generatedFile)).contains(NewClassHandler.METHOD_NAME);
        Class<?> generated = freshlyLoad(classesDir, NewClassHandler.GENERATED_QNAME);
        Method method = generated.getDeclaredMethod(NewClassHandler.METHOD_NAME);
        assertThat(method.invoke(null)).isEqualTo(NewClassHandler.VALUE);

        // The handled trigger class itself is only entered, never edited, on either run.
        assertThat(Files.exists(handledFile)).as("trigger class still present").isTrue();
    }

    // Pins ENGINE-MANIFEST-3.
    @Test
    @DisplayName(
            "without a persisted manifest, a second run over a pre-existing companion class still collides (the collision is not masked)")
    void secondRunWithoutTheManifestStillCollides(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: a companion class already sits on disk (simulating a first run's output whose
        // manifest
        // was never written, or an engine which never recognizes ANY prior output) — deliberately
        // NOT produced via a real first run, so no manifest exists for classesDir's sibling folder
        // either.
        // The placeholder is a real, valid, UNANNOTATED .class (this test class's own compiled
        // bytes) so
        // the engine's own annotation-probe cheap-path skips it cleanly instead of failing to scan
        // it —
        // Files.exists(...) is all createClass's on-disk collision guard ever inspects.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        Path generatedFile = classesDir.resolve("org/kekrop/engine/e7/Generated.class");
        Files.createDirectories(generatedFile.getParent());
        try (InputStream in =
                getClass()
                        .getClassLoader()
                        .getResourceAsStream(getClass().getName().replace('.', '/') + ".class")) {
            assertThat(in).as("this test class's own compiled bytes").isNotNull();
            Files.copy(in, generatedFile);
        }
        ClassLoader handlers = isolatedHandlers(serviceDir, NewClassHandler.class.getName());

        // Act + Assert: createClass still refuses a foreign/unrecognized on-disk file at its
        // derived path.
        assertThatThrownBy(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(NewClassHandler.GENERATED_QNAME);
    }

    // Pins ENGINE-MANIFEST-3.
    @Test
    @DisplayName(
            "a foreign file later placed at a previously engine-owned path is still refused — recognition is by path AND content hash, never path alone (trust boundary)")
    void aForeignFileAtAPreviouslyGeneratedPathIsStillRefused(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: a real first run creates the companion class and records its path AND content
        // hash in
        // the manifest.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, NewClassHandler.class.getName());
        Path generatedFile = classesDir.resolve("org/kekrop/engine/e7/Generated.class");
        new KekropEngine().run(new EngineInput(classesDir, handlers));
        assertThat(generatedFile).exists();

        // Tamper: something ELSE now occupies the EXACT same relative path with DIFFERENT bytes —
        // exactly
        // the scenario that must stay guarded against ("still refusing to overwrite a
        // user-owned file"). A real, valid, UNANNOTATED .class (this test class's own compiled
        // bytes) so
        // the engine's own annotation-probe cheap-path skips it cleanly rather than failing to scan
        // it.
        try (InputStream in =
                getClass()
                        .getClassLoader()
                        .getResourceAsStream(getClass().getName().replace('.', '/') + ".class")) {
            assertThat(in).as("this test class's own compiled bytes").isNotNull();
            Files.copy(in, generatedFile, StandardCopyOption.REPLACE_EXISTING);
        }

        // Act + Assert: a second run must NOT silently overwrite this foreign file just because its
        // PATH
        // was once engine-owned — the manifest's recorded hash no longer matches the file's current
        // bytes,
        // so it is rejected exactly like any other unrecognized on-disk collision, never silently
        // replaced.
        assertThatThrownBy(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(NewClassHandler.GENERATED_QNAME);
    }

    // --- Fixture helpers (mirror KekropEngineNewClassWriteBackTest)
    // -----------------------------------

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
     * loader, so the newly written class is taken from disk. The new class extends {@code Object} and has no
     * external dependencies, so the platform parent suffices.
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
