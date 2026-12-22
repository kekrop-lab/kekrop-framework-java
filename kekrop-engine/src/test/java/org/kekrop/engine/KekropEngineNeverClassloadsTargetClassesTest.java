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
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.engine.e4.AddAlphaHandler;
import org.kekrop.engine.e4.EditedAlpha;
import org.kekrop.engine.e4.ReadOnlyHandler;
import org.kekrop.engine.e4.ReadOnlyTarget;
import org.kekrop.engine.e5.Outer;
import org.kekrop.engine.e5.ReadNeighborsHandler;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * Bucket-A invariant: {@link KekropEngine#run(EngineInput)} never classloads a <b>target</b>
 * class — a {@code .class} file under {@link EngineInput#classesDir()} — while scanning, matching,
 * dispatching handlers, and writing back. The engine reads every target exclusively through the Class-File API
 * ({@code BytecodeMapper.read}, driven off {@code Files.readAllBytes}) and matches handled annotations by
 * name; classloading a target would leak the user's (possibly not-yet-fully-built, possibly conflicting)
 * classes into the build process's own runtime — exactly what {@code FRAMEWORK-MATCHING-2} forbids.
 * <p>
 * This is already pinned for the external-call resolver
 * ({@code ClasspathExternalCallResolverTest#neverClassloadsTheForeignOwner}), which covers one write-side
 * collaborator in isolation. This test pins the invariant on the <b>main run path</b> end-to-end: probe-first
 * selection ({@code AnnotationScanner}), model read, handler dispatch, and write-back all complete for two
 * targets — one the matching handler <i>edits</i> ({@link EditedAlpha}), one it only <i>reads</i>
 * ({@link ReadOnlyTarget}) — while a guard class loader throws if either target's binary name is ever handed
 * to {@code loadClass}. Only the two <b>target</b> FQNs are guarded; the handler classes
 * ({@link AddAlphaHandler}, {@link ReadOnlyHandler}) and their trigger annotations are plugin-side and load
 * normally through the guard's standard delegation (the guard blocks by exact name, not wholesale).
 * <p>
 * Pins EXISTING behaviour (the engine reads targets via {@code Files.readAllBytes} + {@code BytecodeMapper},
 * never via the run's {@link ClassLoader}), so this test passes without any change to the engine.
 */
@DisplayName("KekropEngine.run never classloads a target class under classesDir")
class KekropEngineNeverClassloadsTargetClassesTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // Pins ENGINE-RUN-8.
    // Pins FRAMEWORK-MATCHING-2
    @Test
    @DisplayName(
            "selection, dispatch and write-back complete for edited + read-only targets without ever classloading either")
    void runCompletesWithoutClassloadingAnyTargetClass(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: an EDITED target (its handler calls editClass()) and a READ-ONLY target (its
        // handler only
        // reads currentClass()), each matched by its own handler, loaded through an isolated
        // ServiceLoader
        // registration so the real test-classpath registrations never leak in.
        Path editedFile = copyCompiledClassInto(classesDir, EditedAlpha.class);
        Path readOnlyFile = copyCompiledClassInto(classesDir, ReadOnlyTarget.class);
        byte[] readOnlyBefore = Files.readAllBytes(readOnlyFile);
        ClassLoader handlers =
                isolatedHandlers(
                        serviceDir,
                        AddAlphaHandler.class.getName(),
                        ReadOnlyHandler.class.getName());
        TargetGuardClassLoader guarded =
                new TargetGuardClassLoader(
                        handlers,
                        Set.of(EditedAlpha.class.getName(), ReadOnlyTarget.class.getName()));

        // Act: one full run — probe-first scan, model read, handler dispatch, write-back — over the
        // guarded
        // input loader. Had the engine ever classloaded either target, the guard would throw and
        // the run
        // would abort with an AssertionError instead of completing.
        new KekropEngine().run(new EngineInput(classesDir, guarded));

        // Assert (the guard was never tripped): belt-and-braces on top of "run() didn't throw"
        // above.
        assertThat(guarded.targetClassloadAttempts.get())
                .as("the engine must never classload a target class under classesDir")
                .isZero();

        // Assert (selection + dispatch + write-back actually happened, not a vacuous no-op run):
        // the edited
        // target carries the added method and it executes, read back through kekrop-bytecode (never
        // a classload
        // of the guarded loader) plus a completely FRESH loader outside the guarded input loader.
        assertThat(declaredMethodNames(editedFile)).contains(AddAlphaHandler.METHOD_NAME);
        Object edited =
                freshlyLoad(classesDir, EditedAlpha.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Method addedMethod = edited.getClass().getDeclaredMethod(AddAlphaHandler.METHOD_NAME);
        assertThat(addedMethod.invoke(edited)).isEqualTo(AddAlphaHandler.VALUE);

        // ... while the read-only target — selected and dispatched to, but never edited — stays
        // byte-for-byte
        // identical, proving the write-back stage also ran (it correctly wrote back one class and
        // skipped the
        // other) without ever classloading either target.
        assertThat(Files.readAllBytes(readOnlyFile)).isEqualTo(readOnlyBefore);
    }

    // Pins FRAMEWORK-MATCHING-2
    @Test
    @DisplayName(
            "a classes-folder neighbor and a classpath-only neighbor are read without ever being classloaded")
    void neighborReadsNeverClassloadEitherNeighbor(
            @TempDir Path classesDir, @TempDir Path serviceDir) throws Exception {
        // Arrange: the handled class and ONE neighbor are staged under classesDir; the second
        // neighbor is
        // left out, so only the compile-classpath fallback can resolve it.
        copyCompiledClassInto(classesDir, EditedAlpha.class);
        copyCompiledClassInto(classesDir, Outer.Inner.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, ReadNeighborsHandler.class.getName());
        TargetGuardClassLoader guarded =
                new TargetGuardClassLoader(
                        handlers,
                        Set.of(
                                ReadNeighborsHandler.CLASSES_DIR_NEIGHBOR,
                                ReadNeighborsHandler.CLASSPATH_ONLY_NEIGHBOR));
        ReadNeighborsHandler.NEIGHBORS_READ.set(0);

        // Act: the handler reads both neighbors through the context during one run.
        new KekropEngine().run(new EngineInput(classesDir, guarded));

        // Assert: both reads completed (not a vacuous run) and the guard never saw either
        // neighbor's name.
        assertThat(ReadNeighborsHandler.NEIGHBORS_READ.get()).isEqualTo(2);
        assertThat(guarded.targetClassloadAttempts.get())
                .as(
                        "neither the classes-folder neighbor nor the classpath-only neighbor may be classloaded")
                .isZero();
    }

    // --- Fixture helpers (mirrors KekropEngineRunScopedWorldTest / KekropEngineMemberDispatchTest)
    // ---------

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
     * declaration order. Never touches a {@link ClassLoader}.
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
     * copy on the test classpath. Deliberately independent of the guarded input loader used for the run
     * itself — this is verification tooling, not part of the engine's own classloading.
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
     * listed handler classes resolve against the real test classpath and share the engine's {@link Handler}
     * type; only the {@code META-INF/services} lookup is overridden, isolating this test's handler set from
     * the registrations on the shared test classpath.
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

    /**
     * Delegates everything — class loading and resource lookup alike — to its parent, EXCEPT that
     * {@code loadClass} throws an {@link AssertionError} naming the class whenever asked to load one of the
     * given {@code guardedFqns}. Resources ({@code getResources}/{@code getResourceAsStream}) are always
     * served untouched, since the engine's foreign-type collaborators (the external-call resolver, the
     * unhandled-trigger diagnostic, the anonymous-class desugar) legitimately read a type's {@code .class}
     * as a resource without classloading it — only an actual {@code loadClass} of a guarded name is a
     * violation of the never-classload-the-target invariant.
     */
    private static final class TargetGuardClassLoader extends ClassLoader {
        @NotNull private final Set<String> guardedFqns;
        @NotNull private final AtomicInteger targetClassloadAttempts = new AtomicInteger();

        TargetGuardClassLoader(@NotNull ClassLoader parent, @NotNull Set<String> guardedFqns) {
            super(parent);
            this.guardedFqns = Set.copyOf(guardedFqns);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (guardedFqns.contains(name)) {
                targetClassloadAttempts.incrementAndGet();
                throw new AssertionError("must not classload the target class: " + name);
            }
            return super.loadClass(name, resolve);
        }
    }
}
