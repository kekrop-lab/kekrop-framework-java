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
import org.kekrop.engine.member.MethodMarkedHandler;
import org.kekrop.engine.member.MethodMarkedTarget;
import org.kekrop.engine.member.TypeMarkedTarget;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The execution oracle for member-level handler dispatch in {@link KekropEngine#run(EngineInput)}.
 * <p>
 * A feature annotation can sit on a <b>method</b> of a class rather than on the class itself. The engine
 * must still select the owning handler and fire it. Today it does not: the probe-first pre-filter
 * ({@code AnnotationScanner}) scans <b>all</b> declaration sites, so a class carrying the handled annotation
 * only on a method <b>passes</b> the filter and is read into the model — but
 * {@code KekropEngine.matchingHandlers} then inspects only {@code model.getAnnotationMap()} (the
 * <b>class-level</b> annotations), finds nothing, and returns no handler. So the handler never runs and the
 * class is left untouched. This test pins that gap.
 * <p>
 * Both scenarios use the same {@link MethodMarkedHandler} (owns {@code @MethodMarked}, adds
 * {@code public int kekropTouched()}), supplied through an isolated {@code ServiceLoader} registration (the
 * {@link IsolatingServiceClassLoader} idiom shared with {@code KekropEngineChainTest} /
 * {@code KekropEngineRunScopedWorldTest}) so the real test-classpath registrations never leak in:
 * <ul>
 *   <li><b>Positive control (class-level).</b> {@link TypeMarkedTarget} carries {@code @MethodMarked} at
 *       class level; the handler fires and {@code kekropTouched()} is added and executes — proving the
 *       fixture and handler are wired correctly.</li>
 *   <li><b>Member-level (the gap).</b> {@link MethodMarkedTarget} carries {@code @MethodMarked} on a
 *       <b>method</b> only; the handler must still fire and add {@code kekropTouched()}. Fails if
 *       {@code matchingHandlers} ignores member-level annotations.</li>
 * </ul>
 */
@DisplayName("KekropEngine.run selects a handler for an annotation on a method, not only the class")
class KekropEngineMemberDispatchTest {

    private static final String HANDLER_SERVICE = "META-INF/services/" + Handler.class.getName();

    // --- Positive control: class-level placement fires the handler ---------------------

    // Pins ENGINE-DISPATCH-2.
    @Test
    @DisplayName("class-level @MethodMarked selects the handler and its method executes (control)")
    void classLevelAnnotationFiresTheHandler(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: a class carrying @MethodMarked at CLASS level, with only that handler loaded.
        Path targetFile = copyCompiledClassInto(classesDir, TypeMarkedTarget.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, MethodMarkedHandler.class.getName());

        // Act.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (structure): the regenerated class carries the handler's added method ...
        assertThat(declaredMethodNames(targetFile)).contains(MethodMarkedHandler.METHOD_NAME);
        // ... and (execution oracle) it executes and returns the handler's constant.
        Object instance =
                freshlyLoad(classesDir, TypeMarkedTarget.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Method added = instance.getClass().getDeclaredMethod(MethodMarkedHandler.METHOD_NAME);
        assertThat(added.invoke(instance)).isEqualTo(MethodMarkedHandler.VALUE);
    }

    // --- The gap: member-level placement must fire the same handler (RED today)
    // ----------------------

    // Pins ENGINE-DISPATCH-2.
    // Pins FRAMEWORK-MATCHING-6
    @Test
    @DisplayName("@MethodMarked on a method (not the class) still selects the handler, which fires")
    void methodLevelAnnotationFiresTheHandler(@TempDir Path classesDir, @TempDir Path serviceDir)
            throws Exception {
        // Arrange: a class carrying @MethodMarked on a METHOD only (no class-level annotation),
        // with only
        // that handler loaded. The probe-first pre-filter selects the class (it scans all sites),
        // so the
        // model is built — the handler must then be matched off the method-level annotation and
        // fire.
        Path targetFile = copyCompiledClassInto(classesDir, MethodMarkedTarget.class);
        ClassLoader handlers = isolatedHandlers(serviceDir, MethodMarkedHandler.class.getName());

        // Act.
        new KekropEngine().run(new EngineInput(classesDir, handlers));

        // Assert (structure): the handler fired, so the regenerated class carries its added method.
        // This is
        // the assertion that goes RED today — matchingHandlers reads only class-level
        // getAnnotationMap(), so
        // no handler is selected, the class is never edited, and kekropTouched() is absent.
        assertThat(declaredMethodNames(targetFile)).contains(MethodMarkedHandler.METHOD_NAME);
        // ... and (execution oracle) it executes and returns the handler's constant.
        Object instance =
                freshlyLoad(classesDir, MethodMarkedTarget.class.getName())
                        .getDeclaredConstructor()
                        .newInstance();
        Method added = instance.getClass().getDeclaredMethod(MethodMarkedHandler.METHOD_NAME);
        assertThat(added.invoke(instance)).isEqualTo(MethodMarkedHandler.VALUE);
    }

    // --- Fixture helpers (mirrors KekropEngineRunScopedWorldTest)
    // ------------------------------------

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
     * {@link Handler} type; only the {@code META-INF/services} lookup is overridden, isolating this
     * test's handler set from the registrations on the shared test classpath.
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
