package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.e7.ContentChangingNewClassHandler;
import org.kekrop.engine.e7.NewClassHandler;
import org.kekrop.engine.resource.ResourceRegisteringHandler;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * Adversarial oracle — attacks the {@link GeneratedOutputManifest}-based unclean-rerun fix
 * ({@link KekropEngineUncleanRerunCreateClassTest} and {@code ClassWorld}'s own {@code createClass}/
 * {@code registerResource} exception carve-out) from angles that test class does not already cover:
 * <ul>
 *   <li>the SAME recognition path exercised through {@link Context#registerResource(String, byte[])}
 *       instead of {@link Context#createClass(String)} — positive re-run AND the foreign-file trust
 *       boundary, both already pinned for {@code createClass} but never for {@code registerResource};</li>
 *   <li>a genuine SOURCE CHANGE between the two runs (the second run's handler produces DIFFERENT
 *       content at the identical derived path) — the manifest recognition must key off what is already
 *       on disk at collision time, never silently keep serving the first run's stale bytes;</li>
 *   <li>a {@code classesDir} whose own path contains spaces and non-ASCII (unicode) characters — the
 *       manifest file name is derived from that path's own bytes ({@link GeneratedOutputManifest#manifestFileFor});</li>
 *   <li>an orphaned prior output: a class the FIRST run created that the SECOND run's handler set no
 *       longer produces at all. This pins the documented, accepted trade-off
 *       ({@code GeneratedOutputManifest}'s own class javadoc, "Accumulates, never forgets") rather than
 *       reporting it as a defect: the stale file is left on disk, untouched, and the run still succeeds.</li>
 * </ul>
 */
@DisplayName("adversarial coverage beyond the basic unclean-rerun fixtures")
class KekropEngineUncleanRerunAdversarialTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "registerResource: two consecutive unclean runs registering the SAME resource path both succeed")
    void secondUncleanRunRegisteringTheSameResourceSucceeds(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        Path handledFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, ResourceRegisteringHandler.class.getName());
        Path resourceFile = classesDir.resolve(ResourceRegisteringHandler.RESOURCE_PATH);

        new KekropEngine().run(new EngineInput(classesDir, handlers));
        assertThat(resourceFile).exists();

        // Second run, same classesDir, no clean: must NOT throw on the resource collision either.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        assertThat(Files.readAllBytes(resourceFile)).isEqualTo(ResourceRegisteringHandler.CONTENT);
        assertThat(handledFile).exists();
    }

    // Pins ENGINE-MANIFEST-3.
    @Test
    @DisplayName(
            "registerResource: a foreign file later placed at a previously-registered resource path is still refused (trust boundary)")
    void foreignFileAtAPreviouslyRegisteredResourcePathIsStillRefused(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, ResourceRegisteringHandler.class.getName());
        Path resourceFile = classesDir.resolve(ResourceRegisteringHandler.RESOURCE_PATH);
        new KekropEngine().run(new EngineInput(classesDir, handlers));
        assertThat(resourceFile).exists();

        // Tamper: a foreign file with DIFFERENT bytes now occupies the exact same relative path.
        Files.writeString(resourceFile, "not what this engine wrote", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new KekropEngine().run(new EngineInput(classesDir, handlers)))
                .isInstanceOf(EngineException.class)
                .hasMessageContaining(ResourceRegisteringHandler.RESOURCE_PATH);
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "createClass: a second run whose handler produces DIFFERENT content at the same path still lands the NEW content, not the first run's stale bytes")
    void secondRunWithChangedGeneratedContentOverwritesRatherThanStayingStale(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassLoader handlers =
                isolatedHandlers(serviceDir, ContentChangingNewClassHandler.class.getName());
        Path generatedFile = classesDir.resolve("org/kekrop/engine/e7/Generated.class");

        ContentChangingNewClassHandler.currentValue = 111;
        new KekropEngine().run(new EngineInput(classesDir, handlers));
        assertThat(invokeGenerated(classesDir)).isEqualTo(111);

        // Simulate a source change between the two unclean runs: the SAME handler now produces a
        // DIFFERENT constant at the IDENTICAL createClass-derived path.
        ContentChangingNewClassHandler.currentValue = 222;
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        assertThat(invokeGenerated(classesDir))
                .as(
                        "second run's own new content must be what is on disk, never the first run's stale bytes")
                .isEqualTo(222);
        assertThat(generatedFile).exists();
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "classesDir containing spaces and unicode characters: two consecutive unclean runs still succeed")
    void classesDirWithSpacesAndUnicodeStillWorks(@TempDir Path tempDir, @TempDir Path serviceDir)
            throws Exception {
        Path classesDir = Files.createDirectories(tempDir.resolve("a dir with spaces éè 中文"));
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, NewClassHandler.class.getName());
        Path generatedFile = classesDir.resolve("org/kekrop/engine/e7/Generated.class");

        new KekropEngine().run(new EngineInput(classesDir, handlers));
        assertThat(generatedFile).exists();

        new KekropEngine().run(new EngineInput(classesDir, handlers));

        assertThat(generatedFile).exists();
        assertThat(declaredMethodNames(generatedFile)).contains(NewClassHandler.METHOD_NAME);
    }

    // Pins ENGINE-MANIFEST-2.
    @Test
    @DisplayName(
            "orphaned prior output: a class the first run created but the second run's handler set no longer produces is left on disk, untouched, and the run still succeeds")
    void orphanedPriorOutputIsLeftOnDiskUntouchedRatherThanRemovedOrRejected(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        Path generatedFile = classesDir.resolve("org/kekrop/engine/e7/Generated.class");

        // First run: NewClassHandler creates the companion class.
        ClassLoader firstRunHandlers =
                isolatedHandlers(serviceDir.resolve("run1"), NewClassHandler.class.getName());
        new KekropEngine().run(new EngineInput(classesDir, firstRunHandlers));
        assertThat(generatedFile).exists();
        byte[] afterFirstRun = Files.readAllBytes(generatedFile);

        // Second run: no handler registered at all (the handler set changed, e.g. the feature was
        // removed/reconfigured) — nothing recreates Generated.class this run.
        ClassLoader secondRunHandlers = isolatedHandlers(serviceDir.resolve("run2"));
        new KekropEngine().run(new EngineInput(classesDir, secondRunHandlers));

        // Documented, accepted trade-off (GeneratedOutputManifest's own class javadoc,
        // "Accumulates,
        // never forgets"): the orphaned file is neither removed nor does its presence fail the
        // build —
        // it simply sits there, byte-for-byte unchanged, still remembered as engine-owned for a
        // future run.
        assertThat(generatedFile).exists();
        assertThat(Files.readAllBytes(generatedFile)).isEqualTo(afterFirstRun);
    }

    // --- Fixture helpers (mirror KekropEngineUncleanRerunCreateClassTest)
    // -----------------------------

    /**
     * Loads {@link ContentChangingNewClassHandler#GENERATED_QNAME} fresh from {@code classesDir} and
     * invokes its generated static method — the bytecode->model read direction never reconstructs a
     * real AST for a method body (opaque-body invariant, {@code FRAMEWORK-OPACITY-1}), so the ONLY honest
     * way to observe what a run actually wrote is to execute it, exactly like
     * {@code KekropEngineUncleanRerunCreateClassTest}'s own {@code freshlyLoad} oracle does.
     */
    private static int invokeGenerated(@NotNull Path classesDir) throws Exception {
        URL[] urls = {classesDir.toUri().toURL()};
        try (URLClassLoader loader =
                new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            Class<?> generated =
                    Class.forName(ContentChangingNewClassHandler.GENERATED_QNAME, true, loader);
            Method method = generated.getDeclaredMethod(ContentChangingNewClassHandler.METHOD_NAME);
            return (int) method.invoke(null);
        }
    }

    @NotNull
    private ClassLoader isolatedHandlers(@NotNull Path serviceDir, @NotNull String... handlerFqns)
            throws IOException {
        Files.createDirectories(serviceDir);
        Path serviceFile = serviceDir.resolve("handler-registration");
        Files.write(serviceFile, List.of(handlerFqns));
        return new IsolatingServiceClassLoader(
                getClass().getClassLoader(), HANDLER_SERVICE, serviceFile.toUri().toURL());
    }

    @NotNull
    private static List<String> declaredMethodNames(@NotNull Path classFile) throws IOException {
        KekropPlainClass regenerated =
                (KekropPlainClass) new BytecodeMapper().read(Files.readAllBytes(classFile));
        List<String> names = new java.util.ArrayList<>();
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
